package sleepy.haven.browser.ai

import org.json.JSONObject

/**
 * Scrolls the open page to a sentence and highlights it: the page is scrolled smoothly, then
 * the text is drawn over with a highlighter that fades in and breathes. The same function is
 * in assets/extensions/haven-core/content.js for GeckoView pages. Change both together.
 */
object SourceHighlight {
    /** A script whose result is true when the text was found on the page and is being shown. */
    fun script(text: String, anchor: Float, delayMs: Int): String =
        "(function(){ var run = " + FUNCTION + "; try { return run(" + JSONObject.quote(text) + ", " +
            anchor + ", " + delayMs + "); } catch (e) { return false; } })()"

    private const val FUNCTION = """function (text, anchor, delay) {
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
}"""
}
