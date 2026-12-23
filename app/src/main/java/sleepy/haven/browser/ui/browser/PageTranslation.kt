package sleepy.haven.browser.ui.browser

import org.json.JSONObject

internal object PageTranslation {
    fun toggleScript(language: String): String =
        SCRIPT.replace("__TARGET_LANGUAGE__", JSONObject.quote(language))

    fun setLanguageScript(language: String): String =
        SET_LANGUAGE_SCRIPT.replace("__TARGET_LANGUAGE__", JSONObject.quote(language))

    fun restoreScript(): String = RESTORE_SCRIPT

    private val SET_LANGUAGE_SCRIPT = """
        (function() {
          var target = __TARGET_LANGUAGE__;
          window.__zenTranslationTarget = target;
          var select = document.querySelector('.goog-te-combo');
          if (!select) return 'unavailable';
          select.value = target;
          select.dispatchEvent(new Event('change', { bubbles: true }));
          window.__zenTranslationActive = true;
          return 'changed';
        })();
    """.trimIndent()

    private val RESTORE_SCRIPT = """
        (function() {
          if (window.__zenTranslationTimer) {
            clearInterval(window.__zenTranslationTimer);
            window.__zenTranslationTimer = null;
          }
          window.__zenTranslationLoading = false;
          var select = document.querySelector('.goog-te-combo');
          if (select) {
            select.selectedIndex = 0;
            select.value = '';
            select.dispatchEvent(new Event('input', { bubbles: true }));
            select.dispatchEvent(new Event('change', { bubbles: true }));
          }
          var hostParts = location.hostname.split('.');
          var domains = [''];
          for (var hostIndex = 0; hostIndex < hostParts.length - 1; hostIndex++) {
            var domain = hostParts.slice(hostIndex).join('.');
            domains.push(domain, '.' + domain);
          }
          var paths = ['/'];
          var pathParts = location.pathname.split('/');
          var currentPath = '';
          for (var pathIndex = 1; pathIndex < pathParts.length; pathIndex++) {
            if (!pathParts[pathIndex]) continue;
            currentPath += '/' + pathParts[pathIndex];
            paths.push(currentPath + '/');
          }
          for (var domainIndex = 0; domainIndex < domains.length; domainIndex++) {
            for (var cookiePathIndex = 0; cookiePathIndex < paths.length; cookiePathIndex++) {
              var cookie = 'googtrans=;expires=Thu, 01 Jan 1970 00:00:00 GMT;max-age=0;path=' + paths[cookiePathIndex];
              if (domains[domainIndex]) cookie += ';domain=' + domains[domainIndex];
              document.cookie = cookie;
            }
          }
          window.__zenTranslationActive = false;
          window.__zenTranslationTarget = '';
          return 'reload';
        })();
    """.trimIndent()

    private val SCRIPT = """
        (function() {
          var target = __TARGET_LANGUAGE__;
          window.__zenTranslationTarget = target;
          var hostId = 'haven-translation-widget';
          if (window.__zenTranslationActive) {
            if (window.__zenTranslationTimer) {
              clearInterval(window.__zenTranslationTimer);
              window.__zenTranslationTimer = null;
            }
            window.__zenTranslationLoading = false;
            var currentSelect = document.querySelector('.goog-te-combo');
            if (currentSelect) {
              currentSelect.selectedIndex = 0;
              currentSelect.value = '';
              currentSelect.dispatchEvent(new Event('input', { bubbles: true }));
              currentSelect.dispatchEvent(new Event('change', { bubbles: true }));
            }
            var hostParts = location.hostname.split('.');
            var domains = [''];
            for (var hostIndex = 0; hostIndex < hostParts.length - 1; hostIndex++) {
              var domain = hostParts.slice(hostIndex).join('.');
              domains.push(domain, '.' + domain);
            }
            var paths = ['/'];
            var pathParts = location.pathname.split('/');
            var currentPath = '';
            for (var pathIndex = 1; pathIndex < pathParts.length; pathIndex++) {
              if (!pathParts[pathIndex]) continue;
              currentPath += '/' + pathParts[pathIndex];
              paths.push(currentPath + '/');
            }
            for (var domainIndex = 0; domainIndex < domains.length; domainIndex++) {
              for (var cookiePathIndex = 0; cookiePathIndex < paths.length; cookiePathIndex++) {
                var cookie = 'googtrans=;expires=Thu, 01 Jan 1970 00:00:00 GMT;max-age=0;path=' + paths[cookiePathIndex];
                if (domains[domainIndex]) cookie += ';domain=' + domains[domainIndex];
                document.cookie = cookie;
              }
            }
            window.__zenTranslationActive = false;
            window.__zenTranslationTarget = '';
            return 'restored';
          }
          if (window.__zenTranslationLoading) return 'loading';
          window.__zenTranslationLoading = true;

          function fail() {
            window.__zenTranslationLoading = false;
            window.__zenTranslationError = true;
          }

          function start() {
            if (!window.__zenTranslationLoading) return;
            try {
              function hideGoogleControls() {
                var controls = document.querySelectorAll(
                  'iframe.goog-te-banner-frame,iframe.skiptranslate,.goog-te-banner-frame,.goog-te-menu-frame,.goog-te-balloon-frame,#goog-gt-tt,.goog-tooltip,body > .skiptranslate'
                );
                Array.prototype.forEach.call(controls, function(control) {
                  if (control.id === hostId || (control.closest && control.closest('#' + hostId))) return;
                  if (control.style.getPropertyValue('display') !== 'none' ||
                      control.style.getPropertyPriority('display') !== 'important') {
                    control.style.setProperty('display', 'none', 'important');
                  }
                  if (control.style.getPropertyValue('visibility') !== 'hidden' ||
                      control.style.getPropertyPriority('visibility') !== 'important') {
                    control.style.setProperty('visibility', 'hidden', 'important');
                  }
                });
                if (document.body) {
                  if (document.body.style.getPropertyValue('top') !== '0px' ||
                      document.body.style.getPropertyPriority('top') !== 'important') {
                    document.body.style.setProperty('top', '0px', 'important');
                  }
                  if (document.body.style.getPropertyValue('margin-top') !== '0px' ||
                      document.body.style.getPropertyPriority('margin-top') !== 'important') {
                    document.body.style.setProperty('margin-top', '0px', 'important');
                  }
                }
              }
              if (window.__zenTranslationObserver) {
                window.__zenTranslationObserver.disconnect();
              }
              hideGoogleControls();
              window.__zenTranslationObserver = new MutationObserver(hideGoogleControls);
              window.__zenTranslationObserver.observe(document.documentElement, {
                childList: true,
                subtree: true,
                attributes: true,
                attributeFilter: ['class', 'style']
              });
              var styleId = 'haven-translation-style';
              if (!document.getElementById(styleId)) {
                var style = document.createElement('style');
                style.id = styleId;
                style.textContent = '.goog-te-banner-frame,.goog-te-menu-frame,.goog-te-balloon-frame,#goog-gt-tt,.goog-tooltip{display:none!important;visibility:hidden!important}body{top:0!important;margin-top:0!important}';
                (document.head || document.documentElement).appendChild(style);
              }
              var host = document.getElementById(hostId);
              if (!host) {
                host = document.createElement('div');
                host.id = hostId;
                host.style.cssText = 'position:fixed;left:-10000px;top:-10000px;width:1px;height:1px;overflow:hidden';
                (document.body || document.documentElement).appendChild(host);
              }
              new google.translate.TranslateElement(
                { autoDisplay: false },
                hostId
              );
              var attempts = 0;
              var timer = window.__zenTranslationTimer = setInterval(function() {
                var select = document.querySelector('.goog-te-combo');
                var desired = window.__zenTranslationTarget || target;
                if (select && Array.prototype.some.call(select.options, function(option) {
                  return option.value === desired;
                })) {
                  clearInterval(timer);
                  window.__zenTranslationTimer = null;
                  select.value = desired;
                  select.dispatchEvent(new Event('change', { bubbles: true }));
                  window.__zenTranslationLoading = false;
                  window.__zenTranslationActive = true;
                } else if (++attempts >= 60) {
                  clearInterval(timer);
                  window.__zenTranslationTimer = null;
                  fail();
                }
              }, 100);
            } catch (error) {
              fail();
            }
          }

          if (window.google && google.translate && google.translate.TranslateElement) {
            start();
          } else {
            window.__zenTranslationReady = start;
            var script = document.createElement('script');
            script.src = 'https://translate.google.com/translate_a/element.js?cb=__zenTranslationReady';
            script.onerror = fail;
            document.head.appendChild(script);
          }
          return 'started';
        })();
    """.trimIndent()
}
