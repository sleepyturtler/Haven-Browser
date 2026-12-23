/*
 * Haven Core content script. Talks to the app over the native port "haven":
 *   page -> app   {type:"hello", host}            the page started; app answers with a boost
 *   page -> app   {type:"zap.add", host, selector}
 *   page -> app   {type:"zap.remove", host, selector}   a removal taken back (undo)
 *   app  -> page  {type:"boost", boost}           apply (also live while sliders move)
 *   app  -> page  {type:"zap.start"} / {type:"zap.stop"}
 *   app  -> page  {type:"translate.start", target} / {type:"translate.restore"}
 *   page -> app   {type:"translate.request", batch, target, texts}   text to translate
 *   app  -> page  {type:"translate.result", batch, ok, texts}        its translation
 *   page -> app   {type:"translate.done", ok}                        every batch is back
 * A boost is {enabled, textScale, mode, background, text, link, zapped:[selector]}.
 */
(function () {
  "use strict";
  if (window.__havenCore) return;
  window.__havenCore = true;

  var host = location.hostname.replace(/^www\./, "").toLowerCase();
  var port = null;
  var boost = null;
  var styleEl = null;
  var scaleObserver = null;
  var scaleTimer = null;
  var originals = new WeakMap();
  var zap = null;

  function send(msg) { try { if (port) port.postMessage(msg); } catch (e) {} }

  // ---- Boost: stylesheet ------------------------------------------------

  function cssColor(value) {
    return typeof value === "string" && /^#[0-9a-fA-F]{6}$/.test(value) ? value : null;
  }

  function buildCss(b) {
    var css = [];
    var bg = cssColor(b.background), fg = cssColor(b.text), link = cssColor(b.link);
    if (bg || fg) {
      var skip = ":not(img):not(video):not(canvas):not(picture):not(iframe):not(svg):not(svg *)";
      css.push("html, body, *" + skip + " {" +
        (bg ? " background-color:" + bg + " !important; background-image:none !important;" : "") +
        (fg ? " color:" + fg + " !important; border-color:" + fg + "55 !important;" : "") +
        " }");
    }
    if (link) css.push("a, a *" + " { color:" + link + " !important; }");
    if (b.zapped && b.zapped.length) {
      b.zapped.forEach(function (sel) {
        try { document.querySelector(sel); css.push(sel + " { display:none !important; }"); } catch (e) {}
      });
    }
    return css.join("\n");
  }

  function ensureStyle() {
    if (styleEl && styleEl.isConnected) return styleEl;
    styleEl = document.createElement("style");
    styleEl.id = "haven-boost-style";
    (document.head || document.documentElement).appendChild(styleEl);
    return styleEl;
  }

  // ---- Boost: dark / light ---------------------------------------------

  function luminanceOfPage() {
    function parse(c) {
      var m = /rgba?\((\d+),\s*(\d+),\s*(\d+)(?:,\s*([\d.]+))?\)/.exec(c);
      if (!m) return null;
      var a = m[4] === undefined ? 1 : parseFloat(m[4]);
      if (a < 0.5) return null;
      return (0.2126 * +m[1] + 0.7152 * +m[2] + 0.0722 * +m[3]) / 255;
    }
    var body = document.body && parse(getComputedStyle(document.body).backgroundColor);
    if (body !== null && body !== undefined) return body;
    var root = parse(getComputedStyle(document.documentElement).backgroundColor);
    return root === null ? 1 : root; // an unpainted page is white
  }

  function applyMode(b) {
    var root = document.documentElement;
    root.removeAttribute("data-haven-invert");
    var old = document.getElementById("haven-mode-style");
    if (old) old.remove();
    if (!b.enabled || (b.mode !== "dark" && b.mode !== "light")) {
      watchIcons(false);
      return;
    }
    var lum = luminanceOfPage();
    var needsInvert = b.mode === "dark" ? lum > 0.5 : lum < 0.5;
    var el = document.createElement("style");
    el.id = "haven-mode-style";
    el.textContent = ":root{color-scheme:" + b.mode + "}" + (needsInvert
      ? "html[data-haven-invert]{filter:invert(1) hue-rotate(180deg)!important;background:#fff}" +
        "html[data-haven-invert] img,html[data-haven-invert] video,html[data-haven-invert] picture," +
        "html[data-haven-invert] canvas,html[data-haven-invert] iframe,html[data-haven-invert] object,html[data-haven-invert] embed," +
        "html[data-haven-invert] input[type=image],html[data-haven-invert] [data-haven-keep]{filter:invert(1) hue-rotate(180deg)!important}"
      : "");
    (document.head || document.documentElement).appendChild(el);
    if (needsInvert) root.setAttribute("data-haven-invert", "");
    watchIcons(needsInvert);
  }

  // ---- Boost: icons stay as drawn in dark mode ----------------------------
  // Dark mode inverts the whole page, which turns pictures into negatives.
  // Pictures are put back by the stylesheet above; icons need picking out:
  // a coloured SVG, or a small element whose icon is a background image.
  // Monochrome SVG icons are left to follow the text, or they would turn dark
  // on the dark page and vanish.

  var iconObserver = null;
  var iconTimer = null;
  var seenIcons = new WeakSet();
  var ICON_SELECTOR = 'svg, [role="img"], i, [class*="icon" i], [class*="logo" i], [class*="avatar" i], [class*="emoji" i], [class*="sprite" i]';

  function isColourful(value) {
    if (!value || value === "none") return false;
    if (value.indexOf("url(") !== -1) return true; // a gradient or pattern
    var m = /rgba?\((\d+),\s*(\d+),\s*(\d+)/.exec(value);
    if (!m) return false;
    var max = Math.max(+m[1], +m[2], +m[3]), min = Math.min(+m[1], +m[2], +m[3]);
    return max - min > 40 && max > 40;
  }

  function svgIsColourful(svg) {
    var shapes = svg.querySelectorAll("path, circle, rect, ellipse, polygon, polyline, line, image, g");
    var limit = Math.min(shapes.length, 40);
    for (var i = 0; i < limit; i++) {
      var cs = getComputedStyle(shapes[i]);
      if (isColourful(cs.fill) || isColourful(cs.stroke)) return true;
    }
    return shapes.length === 1 && shapes[0].tagName.toLowerCase() === "image";
  }

  function markIcons() {
    if (!document.documentElement.hasAttribute("data-haven-invert")) return;
    var list = document.querySelectorAll(ICON_SELECTOR);
    var limit = Math.min(list.length, 1500);
    for (var i = 0; i < limit; i++) {
      var el = list[i];
      if (seenIcons.has(el) || el.hasAttribute("data-haven-keep") || el.closest("[data-haven-keep]")) continue;
      seenIcons.add(el);
      var keep = false;
      try {
        if (el.tagName.toLowerCase() === "svg") {
          keep = svgIsColourful(el);
        } else {
          var bg = getComputedStyle(el).backgroundImage;
          if (bg && bg.indexOf("url(") !== -1) {
            var r = el.getBoundingClientRect();
            keep = r.width <= 160 && r.height <= 160;
          }
        }
      } catch (e) {}
      if (keep) el.setAttribute("data-haven-keep", "");
    }
  }

  function watchIcons(on) {
    if (iconObserver) { iconObserver.disconnect(); iconObserver = null; }
    clearTimeout(iconTimer);
    iconTimer = null;
    seenIcons = new WeakSet(); // styles may have changed: look again
    if (!on) {
      var kept = document.querySelectorAll("[data-haven-keep]");
      for (var i = 0; i < kept.length; i++) kept[i].removeAttribute("data-haven-keep");
      return;
    }
    // Not restarted by each change, or a page that never sits still is never looked at.
    function soon() {
      if (!iconTimer) iconTimer = setTimeout(function () { iconTimer = null; markIcons(); }, 350);
    }
    if (document.readyState === "loading") document.addEventListener("DOMContentLoaded", soon, { once: true });
    else soon();
    window.addEventListener("load", function () { seenIcons = new WeakSet(); soon(); }, { once: true });
    iconObserver = new MutationObserver(soon);
    iconObserver.observe(document.documentElement, { childList: true, subtree: true });
  }

  // ---- Boost: text size -------------------------------------------------
  // Pages set sizes in px, so a percentage on <html> does nothing for most of
  // them. Each element that holds text gets its own size, worked out from the
  // size it had before: scaling twice never compounds.

  function textParents(root) {
    var set = new Set();
    var walker = document.createTreeWalker(root, NodeFilter.SHOW_TEXT, {
      acceptNode: function (n) {
        return n.nodeValue && n.nodeValue.trim() ? NodeFilter.FILTER_ACCEPT : NodeFilter.FILTER_REJECT;
      }
    });
    while (walker.nextNode()) {
      var p = walker.currentNode.parentElement;
      if (p && p.id !== "haven-zap-host" && !/^(SCRIPT|STYLE|NOSCRIPT)$/.test(p.tagName)) set.add(p);
    }
    return set;
  }

  // Three passes: put every size back, measure them all, then set the new ones.
  // Measuring while an ancestor is still scaled would scale its children twice.
  function scaleText(percent, root) {
    var parents = Array.from(textParents(root || document.body || document.documentElement));
    parents.forEach(function (el) {
      var was = originals.get(el);
      // A size the page has changed since is the page's own: leave it.
      if (!was || el.style.getPropertyValue("font-size") !== was.set) return;
      if (was.value) el.style.setProperty("font-size", was.value, was.priority);
      else el.style.removeProperty("font-size");
      originals.delete(el);
    });
    if (percent === 100) return;
    var sizes = parents.map(function (el) { return parseFloat(getComputedStyle(el).fontSize); });
    parents.forEach(function (el, i) {
      if (!isFinite(sizes[i])) return;
      var value = el.style.getPropertyValue("font-size");
      var priority = el.style.getPropertyPriority("font-size");
      el.style.setProperty("font-size", (sizes[i] * percent / 100).toFixed(2) + "px", "important");
      originals.set(el, { value: value, priority: priority, set: el.style.getPropertyValue("font-size") });
    });
  }

  function watchText() {
    if (scaleObserver) { scaleObserver.disconnect(); scaleObserver = null; }
    clearTimeout(scaleTimer);
    scaleTimer = null;
    if (!boost || !boost.enabled || boost.textScale === 100 || !document.body) return;
    scaleObserver = new MutationObserver(function () {
      if (scaleTimer) return;
      scaleTimer = setTimeout(function () {
        scaleTimer = null;
        if (!boost || !boost.enabled) return;
        // Resizing restyles the whole page: only do it when there is new text.
        var fresh = Array.from(textParents(document.body)).some(function (el) { return !originals.has(el); });
        if (fresh) scaleText(boost.textScale);
      }, 250);
    });
    scaleObserver.observe(document.body, { childList: true, subtree: true });
  }

  // ---- Boost: apply -----------------------------------------------------

  function apply(b) {
    boost = b;
    var enabled = !!(b && b.enabled);
    ensureStyle().textContent = enabled ? buildCss(b) : "";
    if (document.documentElement) applyMode(b || {});
    var run = function () {
      scaleText(enabled ? boost.textScale : 100);
      watchText();
      if (enabled) applyMode(boost);
    };
    if (document.body) run(); else document.addEventListener("DOMContentLoaded", run, { once: true });
  }

  // ---- Zap --------------------------------------------------------------

  function cssPath(el) {
    function ident(s) { return window.CSS && CSS.escape ? CSS.escape(s) : s.replace(/[^\w-]/g, "\\$&"); }
    function unique(sel) { try { return document.querySelectorAll(sel).length === 1; } catch (e) { return false; } }
    if (el.id && !/\d{4,}/.test(el.id) && unique("#" + ident(el.id))) return "#" + ident(el.id);
    var parts = [], node = el;
    while (node && node.nodeType === 1 && node !== document.documentElement) {
      var part = node.tagName.toLowerCase();
      var classes = Array.prototype.filter.call(node.classList || [], function (c) {
        return c.length < 30 && !/\d{3,}/.test(c) && !/^[a-z0-9]{8,}$/i.test(c);
      }).slice(0, 2);
      if (classes.length) part += "." + classes.map(ident).join(".");
      var same = node.parentElement && Array.prototype.filter.call(node.parentElement.children, function (c) {
        return c.tagName === node.tagName;
      });
      if (same && same.length > 1) part += ":nth-of-type(" + (same.indexOf ? same.indexOf(node) + 1 : Array.prototype.indexOf.call(same, node) + 1) + ")";
      parts.unshift(part);
      var sel = parts.join(" > ");
      if (unique(sel)) return sel;
      if (node.id && !/\d{4,}/.test(node.id) && unique("#" + ident(node.id) + " > " + sel)) {
        return "#" + ident(node.id) + " > " + sel;
      }
      node = node.parentElement;
    }
    return parts.join(" > ");
  }

  function startZap() {
    if (zap) return;
    var hostEl = document.createElement("div");
    hostEl.id = "haven-zap-host";
    hostEl.style.cssText = "all:initial;position:fixed;inset:0;z-index:2147483647;pointer-events:none";
    var root = hostEl.attachShadow({ mode: "closed" });
    root.innerHTML =
      '<style>' +
      '.bar{position:fixed;left:12px;right:12px;bottom:calc(env(safe-area-inset-bottom,0px) + 16px);display:flex;gap:8px;flex-wrap:wrap;' +
      'align-items:center;padding:12px 16px;border-radius:16px;background:#1d1d1f;color:#fff;font:600 14px system-ui;pointer-events:auto;' +
      'box-shadow:0 6px 24px rgba(0,0,0,.35)}' +
      '.bar span{flex:1;font-weight:500;opacity:.9}' +
      'button{font:inherit;border:0;border-radius:10px;padding:9px 14px;color:#fff;background:#ff5a3c;font-weight:600;cursor:pointer}' +
      'button.step{background:#3a3a3c;padding:9px 12px}' +
      'button.step[disabled]{opacity:.35;cursor:default}' +
      '.fx{position:fixed;inset:0;pointer-events:none;overflow:hidden}' +
      '.spark{position:fixed;pointer-events:none;opacity:0;border-radius:1px}' +
      '</style>' +
      '<div class="fx"></div>' +
      '<div class="bar"><span>Tap anything to remove it</span>' +
      '<button class="step undo" aria-label="Undo" disabled>\u21B6 Undo</button>' +
      '<button class="step redo" aria-label="Redo" disabled>Redo \u21B7</button>' +
      '<button class="done">Done</button></div>';
    (document.body || document.documentElement).appendChild(hostEl);
    var doneBtn = root.querySelector(".done");
    var fx = root.querySelector(".fx");
    var undoBtn = root.querySelector(".undo");
    var redoBtn = root.querySelector(".redo");
    // Removals made in this zap: undo takes the last one back, redo hides it again.
    var undoStack = [];
    var redoStack = [];

    function refreshButtons() {
      undoBtn.disabled = undoStack.length === 0;
      redoBtn.disabled = redoStack.length === 0;
    }
    // The page's stylesheet follows the boost's list, so keep that list in step.
    function syncZapped() {
      if (boost && boost.enabled) ensureStyle().textContent = buildCss(boost);
    }
    // ---- The dissolve --------------------------------------------------
    // A zapped element breaks into grains that scatter, then the
    // page closes the gap it leaves, so what is below slides up instead of
    // jumping. Nothing is saved until the animation ends (see commitHide).

    var pending = [];
    var lastPickAt = 0;
    function motionOk() {
      try {
        if (typeof Element.prototype.animate !== "function") return false;
        return !(window.matchMedia && matchMedia("(prefers-reduced-motion: reduce)").matches);
      } catch (e) { return false; }
    }

    function rand(min, max) { return min + Math.random() * (max - min); }

    // Where the element's own pieces are, and their colours, so it breaks into itself.
    function pieces(el, box) {
      var out = [];
      var nodes = [el].concat(Array.from(el.querySelectorAll("*")).slice(0, 60));
      nodes.forEach(function (node) {
        var r = node === el ? box : node.getBoundingClientRect();
        if (r.width < 2 || r.height < 2) return;
        var cs = getComputedStyle(node);
        var bg = cs.backgroundColor;
        if (bg && bg !== "transparent" && !/,\s*0\)$/.test(bg)) out.push({ r: r, color: bg });
        var words = Array.from(node.childNodes).some(function (c) { return c.nodeType === 3 && c.nodeValue.trim(); });
        // Listed twice: text is what the eye follows.
        if (words) out.push({ r: r, color: cs.color }, { r: r, color: cs.color });
        if (node.tagName === "IMG" || node.tagName === "VIDEO") out.push({ r: r, color: "#9aa0a6" });
      });
      if (!out.length) out.push({ r: box, color: getComputedStyle(el).color });
      return out;
    }

    // Grains leave from the left edge to the right, drifting up and apart as they fade.
    function scatter(el, rect) {
      var vw = window.innerWidth, vh = window.innerHeight;
      var from = pieces(el, rect);
      var area = Math.min(rect.width, vw) * Math.min(rect.height, vh);
      var count = Math.max(60, Math.min(240, Math.round(area / 250)));
      var batch = document.createDocumentFragment();
      var grains = [];
      for (var i = 0; i < count; i++) {
        var piece = from[Math.floor(Math.random() * from.length)];
        var x = rand(piece.r.left, piece.r.right), y = rand(piece.r.top, piece.r.bottom);
        if (x < 0 || x > vw || y < 0 || y > vh) continue;
        var size = rand(1.5, 4.5);
        var spark = document.createElement("div");
        spark.className = "spark";
        spark.style.cssText = "left:" + x + "px;top:" + y + "px;width:" + size + "px;height:" + size +
          "px;background:" + piece.color + ";";
        batch.appendChild(spark);
        grains.push({ node: spark, across: Math.max(0, Math.min(1, (x - rect.left) / rect.width)) });
      }
      fx.appendChild(batch);
      grains.forEach(function (grain) {
        var dx = rand(-20, 90), dy = rand(-90, 30), turn = rand(-200, 200);
        var anim = grain.node.animate([
          { opacity: 0, transform: "translate(0,0) rotate(0deg) scale(1)" },
          { opacity: 1, transform: "translate(" + dx * 0.2 + "px," + dy * 0.15 + "px) rotate(" + turn * 0.2 + "deg) scale(1)", offset: 0.2 },
          { opacity: 0, transform: "translate(" + dx + "px," + dy + "px) rotate(" + turn + "deg) scale(.2)" }
        ], { duration: rand(600, 1100), delay: grain.across * 420 + rand(0, 90), easing: "cubic-bezier(.3,.1,.6,1)", fill: "both" });
        anim.onfinish = function () { grain.node.remove(); };
      });
    }

    // The sides of the box that make up the gap an element leaves.
    var BOX_SIDES = ["marginTop", "marginBottom", "paddingTop", "paddingBottom", "borderTopWidth", "borderBottomWidth"];

    function canCollapse(el, cs) {
      return /px$/.test(cs.height) && cs.display !== "inline" && cs.display !== "contents";
    }

    function holdOverflow(entry) {
      entry.overflow = entry.el.style.getPropertyValue("overflow");
      entry.overflowPriority = entry.el.style.getPropertyPriority("overflow");
      entry.el.style.setProperty("overflow", "hidden", "important");
      entry.overflowHeld = true;
    }
    function releaseOverflow(entry) {
      if (!entry.overflowHeld) return;
      entry.overflowHeld = false;
      if (entry.overflow) entry.el.style.setProperty("overflow", entry.overflow, entry.overflowPriority);
      else entry.el.style.removeProperty("overflow");
    }

    // The element is gone for good: hidden, saved with the site's Boost.
    function commitHide(entry) {
      if (entry.committed) return;
      entry.committed = true;
      var at = pending.indexOf(entry);
      if (at !== -1) pending.splice(at, 1);
      if (entry.anim) { try { entry.anim.cancel(); } catch (e) {} entry.anim = null; }
      releaseOverflow(entry);
      entry.el.style.setProperty("display", "none", "important");
      send({ type: "zap.add", host: host, selector: entry.sel });
      if (boost) boost.zapped = (boost.zapped || []).filter(function (x) { return x !== entry.sel; }).concat([entry.sel]);
      syncZapped();
    }

    // Finishes every dissolve still running, so a button press sees a settled page.
    function flush() {
      pending.slice().forEach(commitHide);
    }

    function dissolve(entry) {
      var el = entry.el;
      entry.committed = false;
      if (!motionOk() || !el.isConnected) { commitHide(entry); return; }
      var rect = el.getBoundingClientRect();
      if (rect.width < 2 || rect.height < 2) { commitHide(entry); return; }
      scatter(el, rect);
      var cs = getComputedStyle(el);
      // It comes apart from left to right in step with the grains, then the gap closes.
      var from = { opacity: 1, clipPath: "inset(0 0 0 0%)", filter: "blur(0px)" };
      var gone = { opacity: 0, clipPath: "inset(0 0 0 100%)", filter: "blur(6px)", offset: 0.6 };
      var to = { opacity: 0, clipPath: "inset(0 0 0 100%)", filter: "blur(6px)" };
      if (canCollapse(el, cs)) {
        holdOverflow(entry);
        from.height = gone.height = cs.height;
        to.height = "0px";
        BOX_SIDES.forEach(function (side) { from[side] = gone[side] = cs[side]; to[side] = "0px"; });
      }
      entry.anim = el.animate([from, gone, to], { duration: 900, easing: "ease-in-out", fill: "forwards" });
      pending.push(entry);
      entry.anim.onfinish = function () { commitHide(entry); };
    }

    // An undone removal grows back into its place and fades in.
    function reveal(entry) {
      var el = entry.el;
      if (entry.prev) el.style.setProperty("display", entry.prev, entry.prevPriority);
      else el.style.removeProperty("display");
      send({ type: "zap.remove", host: host, selector: entry.sel });
      if (boost) boost.zapped = (boost.zapped || []).filter(function (x) { return x !== entry.sel; });
      syncZapped();
      if (!motionOk() || !el.isConnected) return;
      var cs = getComputedStyle(el);
      var from = { opacity: 0, transform: "scale(0.92)", filter: "blur(6px)" };
      var to = { opacity: 1, transform: "scale(1)", filter: "blur(0px)" };
      var collapsed = canCollapse(el, cs);
      if (collapsed) {
        holdOverflow(entry);
        from.height = "0px";
        to.height = cs.height;
        BOX_SIDES.forEach(function (side) { from[side] = "0px"; to[side] = cs[side]; });
      }
      var anim = el.animate([from, to], { duration: 420, easing: "cubic-bezier(.2,.8,.2,1)" });
      anim.onfinish = function () { releaseOverflow(entry); };
      anim.oncancel = function () { releaseOverflow(entry); };
    }

    function undo() {
      flush();
      var entry = undoStack.pop();
      if (!entry) return;
      reveal(entry);
      redoStack.push(entry);
      refreshButtons();
    }
    function redo() {
      flush();
      var entry = redoStack.pop();
      if (!entry) return;
      dissolve(entry);
      undoStack.push(entry);
      refreshButtons();
    }

    // Where the finger went down, so a scroll or swipe is not taken for a tap.
    var downAt = null;
    function point(ev) {
      var p = (ev.changedTouches && ev.changedTouches[0]) || ev;
      return { x: p.clientX, y: p.clientY };
    }

    function pick(ev) {
      if (ev.composedPath && ev.composedPath().indexOf(hostEl) !== -1) return;
      ev.preventDefault(); ev.stopPropagation(); ev.stopImmediatePropagation();
      var up = point(ev);
      if (downAt && Math.hypot(up.x - downAt.x, up.y - downAt.y) > 10) return;
      var t = ev.target;
      if (!t || t === document.documentElement || t === document.body) return;
      // One tap fires pointerup, touchend and click: the element is taken once.
      var now = Date.now();
      if (now - lastPickAt < 150) return;
      if (pending.some(function (e) { return e.el === t || e.el.contains(t); })) return;
      lastPickAt = now;
      var sel = cssPath(t);
      var entry = {
        sel: sel,
        el: t,
        prev: t.style.getPropertyValue("display"),
        prevPriority: t.style.getPropertyPriority("display")
      };
      dissolve(entry);
      undoStack.push(entry);
      redoStack = [];
      refreshButtons();
    }
    function swallow(ev) {
      if (ev.composedPath && ev.composedPath().indexOf(hostEl) !== -1) return;
      if (ev.type === "touchstart" || ev.type === "pointerdown") downAt = point(ev);
      ev.preventDefault(); ev.stopPropagation();
    }
    // A touch is handled once: preventDefault on touchend stops the click that would follow.
    function onPress(btn, fn) {
      btn.addEventListener("click", function () { fn(); });
      btn.addEventListener("touchend", function (e) { e.preventDefault(); fn(); });
    }
    onPress(doneBtn, stopZap);
    onPress(undoBtn, undo);
    onPress(redoBtn, redo);

    var pickEvents = ["click", "touchend", "pointerup"];
    var swallowEvents = ["touchstart", "pointerdown", "mouseup", "submit"];
    pickEvents.forEach(function (n) { document.addEventListener(n, pick, true); });
    swallowEvents.forEach(function (n) { document.addEventListener(n, swallow, true); });
    zap = { hostEl: hostEl, pick: pick, swallow: swallow, pickEvents: pickEvents, swallowEvents: swallowEvents, flush: flush };
    send({ type: "zap.state", active: true });
  }

  function stopZap() {
    if (!zap) return;
    if (zap.flush) zap.flush();
    if (zap.pickEvents) zap.pickEvents.forEach(function (n) { document.removeEventListener(n, zap.pick, true); });
    if (zap.swallowEvents) zap.swallowEvents.forEach(function (n) { document.removeEventListener(n, zap.swallow, true); });
    zap.hostEl.remove();
    zap = null;
    send({ type: "zap.state", active: false });
  }

  // ---- Page colour ------------------------------------------------------

  function toHex(css) {
    var m = /rgba?\((\d+),\s*(\d+),\s*(\d+)/.exec(css);
    if (!m) return /^#[0-9a-f]{6}$/i.test(css) ? css : "";
    return "#" + [m[1], m[2], m[3]].map(function (n) { return ("0" + (+n).toString(16)).slice(-2); }).join("");
  }

  function reportTheme() {
    var meta = document.querySelector('meta[name="theme-color"]');
    var color = "";
    if (meta && meta.content) {
      var probe = document.createElement("span");
      probe.style.color = meta.content;
      (document.documentElement).appendChild(probe);
      color = toHex(getComputedStyle(probe).color);
      probe.remove();
    }
    send({ type: "theme", color: color });
  }

  // ---- Page zoom ----------------------------------------------------------

  function setZoom(value) {
    var v = typeof value === "number" && isFinite(value) ? value : 1;
    if (!document.documentElement) return;
    if (Math.abs(v - 1) < 0.001) document.documentElement.style.removeProperty("zoom");
    else document.documentElement.style.setProperty("zoom", String(v));
  }

  // ---- Reader -------------------------------------------------------------
  // The same extraction script as the WebView path (ReaderExtractor.SCRIPT in
  // the app). Keep the two copies together.

  /* Scrolls to a sentence and highlights it. Same function as SourceHighlight.kt, keep both in sync. */
  var showSource = function (text, anchor, delay) {
    var prior = window.__havenSource;
    if (prior) prior(true);

    // One character of the page, flattened the same way for the text and the page:
    // lower case, any white space as one space, curly quotes and long dashes made plain.
    function norm(c) {
      if (/\s/.test(c)) return ' ';
      if (c === '\u2019' || c === '\u2018') return "'";
      if (c === '\u201c' || c === '\u201d' || c === '\u201e') return '"';
      if (c === '\u2013' || c === '\u2014') return '-';
      var lower = c.toLowerCase();
      return lower.length === 1 ? lower : c;
    }

    var flat = [];
    var nodes = [];
    var offsets = [];
    var blocks = new Map();
    // The nearest ancestor that is not inline: text in different ones is different words.
    function blockOf(element) {
      var found = blocks.get(element);
      if (found) return found;
      var display = window.getComputedStyle(element).display;
      var result = (display === 'inline' || display === 'contents') && element.parentElement
        ? blockOf(element.parentElement)
        : element;
      blocks.set(element, result);
      return result;
    }
    var walker = document.createTreeWalker(document.body || document.documentElement, NodeFilter.SHOW_TEXT, null);
    var node;
    var lastBlock = null;
    while ((node = walker.nextNode())) {
      var parent = node.parentElement;
      var value = node.nodeValue;
      if (!parent || !value) continue;
      var tag = parent.tagName;
      if (tag === 'SCRIPT' || tag === 'STYLE' || tag === 'NOSCRIPT' || tag === 'TEMPLATE') continue;
      var block = blockOf(parent);
      // A new block starts a new word; inline pieces of one word (<b>Hon</b>véd) stay joined.
      if (block !== lastBlock && flat.length && flat[flat.length - 1] !== ' ') {
        flat.push(' ');
        nodes.push(node);
        offsets.push(0);
      }
      for (var i = 0; i < value.length; i++) {
        var ch = norm(value.charAt(i));
        if (ch === ' ' && (flat.length === 0 || flat[flat.length - 1] === ' ')) continue;
        flat.push(ch);
        nodes.push(node);
        offsets.push(i);
      }
      lastBlock = block;
    }
    var hay = flat.join('');

    var query = [];
    for (var k = 0; k < text.length; k++) {
      var c = norm(text.charAt(k));
      if (c === ' ' && (query.length === 0 || query[query.length - 1] === ' ')) continue;
      query.push(c);
    }
    while (query.length && query[query.length - 1] === ' ') query.pop();
    var q = query.join('');
    if (q.length < 8) return false;
    var words = q.split(' ');

    // Exact first; otherwise the first and last few words, for text the page broke up differently.
    function locate(from) {
      var at = hay.indexOf(q, from);
      if (at >= 0) return [at, at + q.length];
      if (words.length >= 8) {
        var head = words.slice(0, 4).join(' ');
        var tail = words.slice(-4).join(' ');
        var h = hay.indexOf(head, from);
        if (h >= 0) {
          var t = hay.indexOf(tail, h + head.length);
          if (t >= 0 && t + tail.length - h < q.length * 1.6 + 40) return [h, t + tail.length];
        }
      }
      return null;
    }

    var range = null;
    var segments = [];
    var drawn = '';
    var from = 0;
    for (var tries = 0; tries < 6; tries++) {
      var span = locate(from);
      if (!span) break;
      var candidate = document.createRange();
      candidate.setStart(nodes[span[0]], offsets[span[0]]);
      candidate.setEnd(nodes[span[1] - 1], offsets[span[1] - 1] + 1);
      // A copy of the text that is hidden (a mobile menu, a collapsed section) has no boxes.
      if (candidate.getClientRects().length) {
        range = candidate;
        // One range per text node: the whole range also reports the boxes of elements inside it,
        // which draw the highlight twice over.
        for (var m = span[0]; m < span[1]; m++) {
          var last = segments[segments.length - 1];
          if (!last || last.startContainer !== nodes[m]) {
            last = document.createRange();
            last.setStart(nodes[m], offsets[m]);
            segments.push(last);
          }
          last.setEnd(nodes[m], offsets[m] + 1);
        }
        break;
      }
      from = span[0] + 1;
    }
    if (!range) return false;

    var host = document.createElement('div');
    host.setAttribute('aria-hidden', 'true');
    host.style.cssText = 'position:absolute;left:0;top:0;width:0;height:0;pointer-events:none;' +
      'z-index:2147483647;opacity:0;';
    var boxes = [];
    var layer = document.createElement('div');
    layer.style.cssText = 'opacity:0.45;';
    host.appendChild(layer);
    var alive = true;
    var frame = 0;
    var startTimer = 0;
    var endTimer = 0;
    var events = ['pointerdown', 'touchstart', 'keydown', 'wheel'];

    // One box per line of text: pieces in different fonts or links are joined.
    function lines(parts) {
      var out = [];
      for (var s = 0; s < parts.length; s++) {
        var rects = parts[s].getClientRects();
        for (var a = 0; a < rects.length; a++) {
          var r = rects[a];
          if (!(r.width > 1 && r.height > 1)) continue;
          var line = out[out.length - 1];
          var overlap = line ? Math.min(line.bottom, r.bottom) - Math.max(line.top, r.top) : 0;
          if (line && overlap > Math.min(line.bottom - line.top, r.height) / 2 &&
              r.left - line.right < 12 && line.left - r.right < 12) {
            line.left = Math.min(line.left, r.left);
            line.right = Math.max(line.right, r.right);
            line.top = Math.min(line.top, r.top);
            line.bottom = Math.max(line.bottom, r.bottom);
          } else {
            out.push({ left: r.left, right: r.right, top: r.top, bottom: r.bottom });
          }
        }
      }
      for (var o = 0; o < out.length; o++) {
        out[o].width = out[o].right - out[o].left;
        out[o].height = out[o].bottom - out[o].top;
      }
      return out;
    }

    // Boxes sit in document coordinates and are re-measured every frame, so a late image
    // that pushes the text down moves the highlight with it.
    function place() {
      var left = window.pageXOffset;
      var top = window.pageYOffset;
      var list = lines(segments);
      // Writing styles every frame forces a layout every frame: only write when something moved.
      var key = left + ',' + top + JSON.stringify(list);
      if (key === drawn) return;
      drawn = key;
      while (boxes.length < list.length) {
        var box = document.createElement('div');
        box.style.cssText = 'position:absolute;border-radius:5px;background:rgb(255,200,0);' +
          'transform-origin:left center;';
        layer.appendChild(box);
        boxes.push(box);
      }
      for (var b = 0; b < boxes.length; b++) {
        var one = boxes[b];
        if (b < list.length) {
          one.style.display = 'block';
          one.style.left = (list[b].left + left - 3) + 'px';
          one.style.top = (list[b].top + top - 2) + 'px';
          one.style.width = (list[b].width + 6) + 'px';
          one.style.height = (list[b].height + 4) + 'px';
        } else {
          one.style.display = 'none';
        }
      }
    }

    function follow() {
      if (!alive) return;
      place();
      frame = window.requestAnimationFrame(follow);
    }

    function clear(now) {
      if (!alive) return;
      alive = false;
      window.cancelAnimationFrame(frame);
      window.clearTimeout(startTimer);
      window.clearTimeout(endTimer);
      for (var e = 0; e < events.length; e++) window.removeEventListener(events[e], stop, true);
      window.__havenSource = null;
      if (now || !host.animate) {
        host.remove();
        return;
      }
      host.animate([{ opacity: 1 }, { opacity: 0 }], { duration: 350, easing: 'ease-in', fill: 'forwards' })
        .onfinish = function () { host.remove(); };
    }

    function stop() { clear(false); }

    function begin() {
      if (!alive) return;
      var rect = range.getBoundingClientRect();
      var scroller = document.scrollingElement || document.documentElement;
      if (scroller.scrollHeight > window.innerHeight + 8) {
        window.scrollTo({ top: Math.max(0, rect.top + window.pageYOffset - window.innerHeight * anchor), behavior: 'smooth' });
      } else {
        var element = range.startContainer.parentElement;
        if (element && element.scrollIntoView) element.scrollIntoView({ behavior: 'smooth', block: 'center' });
      }
      if (host.animate) {
        // Fades in, then breathes twice so the eye finds it once the scrolling stops.
        host.animate(
          [
            { opacity: 0, offset: 0 },
            { opacity: 1, offset: 0.12 },
            { opacity: 0.6, offset: 0.4 },
            { opacity: 1, offset: 0.7 },
            { opacity: 0.92, offset: 1 }
          ],
          { duration: 2400, easing: 'ease-in-out', fill: 'forwards' }
        );
        // Each line is drawn from its left edge, like a highlighter pen.
        for (var n = 0; n < boxes.length; n++) {
          boxes[n].animate(
            [{ transform: 'scaleX(0)' }, { transform: 'scaleX(1)' }],
            { duration: 500, delay: n * 110, easing: 'cubic-bezier(0.2, 0.7, 0.2, 1)', fill: 'backwards' }
          );
        }
      } else {
        host.style.opacity = '1';
      }
      for (var e = 0; e < events.length; e++) window.addEventListener(events[e], stop, true);
      endTimer = window.setTimeout(stop, 15000);
    }

    window.__havenSource = clear;
    place();
    document.documentElement.appendChild(host);
    frame = window.requestAnimationFrame(follow);
    startTimer = window.setTimeout(begin, delay || 0);
    return true;
  };

  // Rating badges ("7.8") paired with the name beside them, best first: a small model cannot do this itself.
  function ratingsOnPage() {
    var badges = Array.prototype.filter.call(document.body.querySelectorAll('span,div'), function (el) {
      return !el.children.length && /^(10(\.0)?|\d\.\d)$/.test(el.textContent.trim());
    });
    var found = [];
    badges.forEach(function (badge) {
      var box = badge.parentElement;
      for (var up = 0; box && up < 5; up++, box = box.parentElement) {
        if (badges.filter(function (b) { return box.contains(b); }).length > 1) return;
        var walker = document.createTreeWalker(box, 4), node;
        while ((node = walker.nextNode())) {
          var name = node.nodeValue.trim();
          if (/\p{L}{2}/u.test(name)) { found.push([name, parseFloat(badge.textContent)]); return; }
        }
      }
    });
    if (found.length < 3) return "";
    found.sort(function (a, b) { return b[1] - a[1]; });
    var list = found.slice(0, 40).map(function (f) { return f[0] + " " + f[1].toFixed(1); });
    return "Highest rating: " + list[0] + ". All ratings, best first: " + list.join("; ");
  }

  // The article for the AI: Mozilla's Readability finds it, Turndown keeps its headings and lists.
  // Empty when the article is only a small part of the screen (scoreboards, dashboards).
  function articleMarkdown(screen) {
    try {
      var article = new Readability(document.cloneNode(true), { serializer: function (el) { return el; } }).parse();
      if (!article || article.textContent.length < screen.length / 3) return "";
      var service = new TurndownService({ headingStyle: "atx", bulletListMarker: "-" });
      // Plain words only: link addresses cost tokens, and marks stop an answer matching the page.
      service.escape = function (text) { return text; };
      service.remove(["script", "style", "button", "img", "figure", "iframe"]);
      service.addRule("plain", {
        filter: ["a", "em", "i", "strong", "b"],
        replacement: function (content) { return content; }
      });
      return service.turndown(article.content).slice(0, 60000);
    } catch (e) {
      return "";
    }
  }

  function extractReader() {
    return (function () {
  var BLOCK_SELECTOR = 'h1,h2,h3,h4,h5,h6,p,li,blockquote,pre';
  var NOISE = { NAV: 1, ASIDE: 1, FOOTER: 1, HEADER: 1, FORM: 1, BUTTON: 1, DIALOG: 1 };
  // ARIA landmarks that are chrome around an article, not the article.
  var NOISE_ROLES = { banner: 1, complementary: 1, navigation: 1, contentinfo: 1, search: 1, menu: 1, menubar: 1, dialog: 1, alertdialog: 1 };
  // Chrome headings that survive the noise filter but say nothing in a reader.
  var JUNK_HEADINGS = { contents: 1, 'table of contents': 1, 'inhaltsverzeichnis': 1, inhalt: 1, menu: 1, navigation: 1 };

  function textOf(el) {
    if (!el) return '';
    var raw = el.innerText;
    if (raw === undefined || raw === null) raw = el.textContent || '';
    return String(raw).replace(/\s+/g, ' ').trim();
  }

  function isVisible(el) {
    try {
      var s = window.getComputedStyle(el);
      if (!s) return true;
      if (s.display === 'none' || s.visibility === 'hidden') return false;
      if (parseFloat(s.opacity) === 0) return false;
    } catch (e) {}
    return true;
  }

  function role(el) {
    var explicit = el.getAttribute && el.getAttribute('role');
    return explicit ? String(explicit).toLowerCase() : '';
  }

  // Cookie walls, donation banners and newsletter pop-ups paint over the
  // article, and their text often outscores the real one. Everything
  // pinned to the viewport is chrome, never the story. Memoised per run:
  // thousands of candidates share the same ancestors, and
  // getComputedStyle is the expensive part of this pass.
  var overlayMemo = new Map();
  function isOverlay(el) {
    if (overlayMemo.has(el)) return overlayMemo.get(el);
    var pinned = false;
    try {
      var s = window.getComputedStyle(el);
      if (s && (s.position === 'fixed' || s.position === 'sticky')) pinned = true;
    } catch (e) {}
    if (!pinned && el !== document.body && el.parentElement) pinned = isOverlay(el.parentElement);
    overlayMemo.set(el, pinned);
    return pinned;
  }

  // Landmarks and overlays that are not the article: walking up from a
  // block (or a candidate container) tells us whether it belongs to one.
  function inNoiseChrome(el, stopAt) {
    var node = el;
    while (node && node !== stopAt) {
      if (NOISE_ROLES[role(node)]) return true;
      if (node.getAttribute && node.getAttribute('aria-hidden') === 'true') return true;
      node = node.parentElement;
    }
    return false;
  }

  function linkShare(el) {
    var total = textOf(el).length;
    if (total === 0) return 1;
    var links = el.querySelectorAll('a');
    var len = 0;
    for (var i = 0; i < links.length; i++) len += textOf(links[i]).length;
    return len / total;
  }

  function meta(selector) {
    var el = document.querySelector(selector);
    if (!el) return '';
    var value = el.content !== undefined && el.content !== null ? el.content : textOf(el);
    return String(value).replace(/\s+/g, ' ').trim();
  }

  var candidates = document.querySelectorAll('article, main, [role="main"], section, div, td');
  function collect(skipChrome) {
    var scored = [];
    for (var i = 0; i < candidates.length; i++) {
      var el = candidates[i];
      if (!isVisible(el)) continue;
      if (skipChrome && (isOverlay(el) || inNoiseChrome(el, document.body))) continue;
      var length = textOf(el).length;
      if (length < 300) continue;
      var share = linkShare(el);
      if (share > 0.6 && length < 2000) continue;
      scored.push({ el: el, length: length, score: length - 1.2 * length * share + 30 * el.querySelectorAll('p').length });
    }
    return scored;
  }

  // Overlay filtering is the usual answer, but a site that pins its whole
  // layout (an app shell) would then have no candidates at all: fall back
  // to the unfiltered scan rather than declaring the page unreadable.
  var scored = collect(true);
  if (scored.length === 0) scored = collect(false);
  if (scored.length === 0) return null;

  var longest = 0;
  for (var l = 0; l < scored.length; l++) {
    if (scored[l].length > longest) longest = scored[l].length;
  }

  var winner = scored[0];
  for (var s = 1; s < scored.length; s++) {
    if (scored[s].score > winner.score) winner = scored[s];
  }

  // The whole page usually wins on raw text. Prefer the most nested
  // container that still holds nearly all of it, so the article body wins
  // over the shell around it.
  var chosen = winner.el;
  var deepest = -1;
  for (var c = 0; c < scored.length; c++) {
    if (scored[c].length < longest * 0.85) continue;
    var depth = 0;
    var node = scored[c].el;
    while (node) { depth++; node = node.parentElement; }
    if (depth > deepest) { deepest = depth; chosen = scored[c].el; }
  }

  function insideNoise(el) {
    var p = el.parentElement;
    while (p && p !== chosen) {
      if (NOISE[(p.tagName || '').toUpperCase()]) return true;
      if (NOISE_ROLES[role(p)] || role(p) === 'button') return true;
      if (p.getAttribute && p.getAttribute('aria-hidden') === 'true') return true;
      p = p.parentElement;
    }
    return false;
  }

  function insideBlock(el) {
    var p = el.parentElement;
    while (p && p !== chosen) {
      var tag = (p.tagName || '').toLowerCase();
      if (tag === 'li' || tag === 'blockquote' || tag === 'pre' || tag === 'figcaption') return true;
      p = p.parentElement;
    }
    return false;
  }

  // A block's text without its buttons ("Share", "Follow"), which are controls, not the story.
  function proseOf(el) {
    if (role(el) === 'button') return '';
    var buttons = 'button,[role="button"]';
    if (!el.querySelector(buttons)) return textOf(el);
    var copy = el.cloneNode(true);
    var found = copy.querySelectorAll(buttons);
    for (var i = 0; i < found.length; i++) found[i].parentNode.removeChild(found[i]);
    return textOf(copy);
  }

  var blocks = [];
  var nodes = chosen.querySelectorAll(BLOCK_SELECTOR);
  for (var b = 0; b < nodes.length; b++) {
    var node = nodes[b];
    if (!isVisible(node)) continue;
    if (insideNoise(node) || insideBlock(node)) continue;
    var text = proseOf(node);
    if (text.length < 2) continue;
    if (linkShare(node) > 0.7) continue;
    var tag = node.tagName.toLowerCase();
    if (tag === 'h1' || tag === 'h2' || tag === 'h3') {
      if (JUNK_HEADINGS[text.toLowerCase()]) continue;
    }
    blocks.push({ kind: tag, text: text });
  }

  var merged = [];
  for (var m = 0; m < blocks.length; m++) {
    var previous = merged[merged.length - 1];
    if (previous && previous.text === blocks[m].text) continue;
    merged.push(blocks[m]);
  }
  if (merged.length === 0) return null;

  var title = meta('meta[property="og:title"]') || meta('meta[name="twitter:title"]');
  if (!title) {
    var heading = document.querySelector('h1');
    title = heading ? textOf(heading) : '';
  }
  if (!title) title = String(document.title || '').trim();

  var byline = meta('meta[name="author"]') || meta('meta[property="article:author"]');
  if (!byline) {
    var author = document.querySelector('[rel="author"], .author, .byline');
    if (author) byline = textOf(author).slice(0, 80);
  }

  var site = meta('meta[property="og:site_name"]') || location.hostname.replace(/^www\./, '');

  return { title: title, site: site, byline: byline, blocks: merged };
})();
  }

  // ---- Translation ------------------------------------------------------
  // The page's text goes to the app in batches; the app translates it (it has
  // the network) and sends it back, and each answer replaces its text in place.
  // Every node keeps its original, so a second tap puts the page back.

  var trans = null;
  var transBatchId = 0;
  var SKIP_TAGS = { SCRIPT: 1, STYLE: 1, NOSCRIPT: 1, TEXTAREA: 1, CODE: 1, PRE: 1, SVG: 1, CANVAS: 1, IFRAME: 1, OBJECT: 1, INPUT: 1 };

  function translatable(node) {
    var value = node.nodeValue;
    if (!value || value.length < 2 || !/\p{L}/u.test(value)) return false;
    var el = node.parentElement;
    if (!el || el.getClientRects().length === 0) return false; // hidden
    for (var p = el; p; p = p.parentElement) {
      if (SKIP_TAGS[(p.tagName || "").toUpperCase()]) return false;
      if (p.isContentEditable) return false;
      if (p.getAttribute && (p.getAttribute("translate") === "no" || (p.classList && p.classList.contains("notranslate")))) return false;
    }
    return true;
  }

  function collectText(root) {
    var found = [];
    if (!root) return found;
    if (root.nodeType === 3) { if (translatable(root)) found.push(root); return found; }
    var walker = document.createTreeWalker(root, NodeFilter.SHOW_TEXT, null);
    var node;
    while ((node = walker.nextNode())) { if (translatable(node)) found.push(node); }
    return found;
  }

  function sendBatches(nodes) {
    if (!trans) return;
    // What the reader can see goes first, so the page changes where they are looking.
    var h = window.innerHeight || 800;
    var seen = [], rest = [];
    nodes.forEach(function (node) {
      if (trans.known.has(node)) return;
      var r = node.parentElement.getBoundingClientRect();
      (r.bottom > -h * 0.5 && r.top < h * 1.5 ? seen : rest).push(node);
    });
    var batch = [], chars = 0;
    function flush() {
      if (!batch.length || !trans) return;
      var id = ++transBatchId;
      trans.pending[id] = batch;
      send({ type: "translate.request", batch: id, target: trans.target, texts: batch.map(function (e) { return e.core; }) });
      batch = []; chars = 0;
    }
    seen.concat(rest).forEach(function (node) {
      var original = node.nodeValue;
      var m = /^(\s*)([\s\S]*?)(\s*)$/.exec(original);
      var entry = { node: node, original: original, lead: m[1], core: m[2], trail: m[3], applied: null };
      trans.known.set(node, entry);
      trans.list.push(entry);
      batch.push(entry);
      chars += entry.core.length;
      if (batch.length >= 50 || chars >= 3500) flush();
    });
    flush();
  }

  function startTranslation(target) {
    stopTranslation();
    if (!document.body) { send({ type: "translate.done", ok: false }); return; }
    var nodes = collectText(document.body);
    if (!nodes.length) { send({ type: "translate.done", ok: false }); return; }
    trans = { target: target, known: new WeakMap(), list: [], pending: {}, anyOk: false, doneSent: false, observer: null, timer: null, added: [] };
    sendBatches(nodes);
    // Text the page adds later (a feed, a single-page app) is translated too.
    trans.observer = new MutationObserver(function (records) {
      if (!trans) return;
      records.forEach(function (r) { for (var i = 0; i < r.addedNodes.length; i++) trans.added.push(r.addedNodes[i]); });
      clearTimeout(trans.timer);
      trans.timer = setTimeout(function () {
        if (!trans) return;
        var added = trans.added; trans.added = [];
        var fresh = [];
        added.forEach(function (n) { if (n.isConnected) fresh = fresh.concat(collectText(n)); });
        if (fresh.length) sendBatches(fresh);
      }, 600);
    });
    trans.observer.observe(document.body, { childList: true, subtree: true });
  }

  function onTranslateResult(msg) {
    if (!trans) return;
    var entries = trans.pending[msg.batch];
    if (!entries) return;
    delete trans.pending[msg.batch];
    if (msg.ok && msg.texts && msg.texts.length === entries.length) {
      trans.anyOk = true;
      entries.forEach(function (e, i) {
        var text = msg.texts[i];
        if (typeof text !== "string" || !e.node.isConnected) return;
        e.applied = e.lead + text + e.trail;
        e.node.nodeValue = e.applied;
      });
    }
    if (!trans.doneSent && Object.keys(trans.pending).length === 0) {
      trans.doneSent = true;
      send({ type: "translate.done", ok: trans.anyOk });
    }
  }

  function stopTranslation() {
    if (!trans) return;
    var t = trans;
    trans = null;
    if (t.observer) t.observer.disconnect();
    clearTimeout(t.timer);
    t.list.forEach(function (e) {
      // A node the page has rewritten since is left as the page made it.
      if (e.applied !== null && e.node.nodeValue === e.applied) e.node.nodeValue = e.original;
    });
  }

  // ---- Connection to the app -------------------------------------------

  try {
    port = browser.runtime.connectNative("haven");
    port.onMessage.addListener(function (msg) {
      if (!msg) return;
      if (msg.type === "boost") apply(msg.boost || null);
      else if (msg.type === "zoom") setZoom(msg.value);
      else if (msg.type === "reader.extract") {
        var payload = "";
        try {
          // "screen" is for the AI: app-like pages keep their text outside paragraphs.
          var screen = document.body ? String(document.body.innerText || "").slice(0, 20000) : "";
          payload = JSON.stringify(Object.assign(extractReader() || {}, { screen: screen, markdown: articleMarkdown(screen), ratings: document.body ? ratingsOnPage() : "" }));
        } catch (e) {}
        send({ type: "reader.result", id: msg.id, payload: payload });
      }
      else if (msg.type === "highlight.show") {
        var found = false;
        try { found = !!showSource(String(msg.text || ""), Number(msg.anchor) || 0.35, Number(msg.delay) || 0); } catch (e) {}
        send({ type: "highlight.result", id: msg.id, found: found });
      }
      else if (msg.type === "zap.start") startZap();
      else if (msg.type === "zap.stop") stopZap();
      else if (msg.type === "translate.start") startTranslation(String(msg.target || "en"));
      else if (msg.type === "translate.restore") stopTranslation();
      else if (msg.type === "translate.result") onTranslateResult(msg);
    });
    port.onDisconnect.addListener(function () { port = null; });
    send({ type: "hello", host: host });
    document.addEventListener("DOMContentLoaded", reportTheme, { once: true });
    window.addEventListener("load", reportTheme, { once: true });
  } catch (e) { /* not running inside Haven */ }
})();
