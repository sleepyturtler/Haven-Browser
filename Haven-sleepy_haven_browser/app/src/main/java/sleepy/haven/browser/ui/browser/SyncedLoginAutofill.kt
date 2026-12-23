package sleepy.haven.browser.ui.browser

import sleepy.haven.browser.sync.SyncedLogin
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI

internal object SyncedLoginAutofill {
    fun matchingForUrl(logins: List<SyncedLogin>, url: String?): List<SyncedLogin> {
        val pageOrigin = secureOrigin(url) ?: return emptyList()
        return logins.filter { secureOrigin(it.hostname) == pageOrigin }
    }

    fun offerScript(logins: List<SyncedLogin>, title: String): String {
        val records = JSONArray()
        logins.take(8).forEach { login ->
            records.put(
                JSONObject()
                    .put("username", login.username)
                    .put("password", login.password)
                    .put("usernameField", login.usernameField)
                    .put("passwordField", login.passwordField),
            )
        }
        return SCRIPT
            .replace("__LOGINS__", records.toString())
            .replace("__TITLE__", JSONObject.quote(title))
    }

    private fun secureOrigin(value: String?): String? {
        val uri = runCatching { URI(value) }.getOrNull() ?: return null
        if (!uri.scheme.equals("https", ignoreCase = true) || uri.host.isNullOrEmpty()) return null
        val port = if (uri.port == 443 || uri.port == -1) "" else ":${uri.port}"
        return "https://${uri.host.lowercase()}$port"
    }

    private val SCRIPT = """
        (function(logins, title) {
          if (!logins.length || !document.documentElement) return;
          var hostId = 'haven-saved-login-offer';
          if (window.__zenLoginObserver) window.__zenLoginObserver.disconnect();
          var previousHost = document.getElementById(hostId);
          if (previousHost) previousHost.remove();

          function visible(input) {
            if (!input || input.disabled || input.type === 'hidden') return false;
            var style = window.getComputedStyle(input);
            return style.display !== 'none' && style.visibility !== 'hidden' && input.getClientRects().length > 0;
          }

          function passwordInput(login, form) {
            var inputs = Array.prototype.slice.call(form.querySelectorAll('input[type="password"]'));
            if (login.passwordField) {
              var named = inputs.find(function(input) {
                return input.name === login.passwordField || input.id === login.passwordField;
              });
              if (visible(named)) return named;
            }
            return inputs.find(visible) || null;
          }

          function usernameInput(login, form, password) {
            var inputs = Array.prototype.slice.call(form.querySelectorAll('input'));
            if (login.usernameField) {
              var named = inputs.find(function(input) {
                return input.name === login.usernameField || input.id === login.usernameField;
              });
              if (visible(named)) return named;
            }
            var passwordIndex = inputs.indexOf(password);
            var beforePassword = inputs.slice(0, passwordIndex).reverse();
            return beforePassword.find(function(input) {
              return visible(input) && /^(text|email|tel)$/i.test(input.type);
            }) || null;
          }

          function setValue(input, value) {
            if (!input) return;
            var setter = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set;
            setter.call(input, value);
            input.dispatchEvent(new Event('input', { bubbles: true }));
            input.dispatchEvent(new Event('change', { bubbles: true }));
          }

          function showOffer() {
            if (document.getElementById(hostId)) return;
            var password = document.querySelector('input[type="password"]');
            if (!visible(password)) return;
            var form = password.form || password.closest('form') || document;
            var targetInput = (document.activeElement && visible(document.activeElement)) ? document.activeElement : password;
            var rect = targetInput ? targetInput.getBoundingClientRect() : null;
            var host = document.createElement('div');
            host.id = hostId;
            var topPos = rect ? Math.min(window.innerHeight - 130, Math.max(8, rect.bottom + 6)) : null;
            var leftPos = rect ? Math.max(12, Math.min(rect.left, window.innerWidth - 300)) : 12;
            if (topPos !== null) {
              host.style.cssText = 'all:initial;position:fixed;z-index:2147483647;left:' + leftPos + 'px;top:' + topPos + 'px;max-width:calc(100vw - 24px);pointer-events:none';
            } else {
              host.style.cssText = 'all:initial;position:fixed;z-index:2147483647;left:12px;right:12px;bottom:16px;pointer-events:none';
            }
            var shadow = host.attachShadow({ mode: 'closed' });
            var style = document.createElement('style');
            style.textContent = '.card{font:14px sans-serif;color:#f4f4f6;background:#2c2c2e;border:1px solid #3a3a3c;border-radius:14px;padding:10px 12px;box-shadow:0 8px 32px #0008;pointer-events:auto}.title{font-weight:600;font-size:13px;color:#a1a1aa;margin:0 0 8px}.options{display:flex;flex-wrap:wrap;gap:8px}button{font:inherit;font-size:14px;color:#f4f4f6;background:#3a3a3c;border:0;border-radius:10px;padding:8px 12px;max-width:100%;overflow:hidden;text-overflow:ellipsis;cursor:pointer}button:active{background:#48484a}';
            shadow.appendChild(style);
            var card = document.createElement('div');
            card.className = 'card';
            var heading = document.createElement('div');
            heading.className = 'title';
            heading.textContent = title;
            card.appendChild(heading);
            var options = document.createElement('div');
            options.className = 'options';
            logins.forEach(function(login) {
              var button = document.createElement('button');
              button.type = 'button';
              button.textContent = login.username || title;
              button.addEventListener('click', function() {
                var activePassword = passwordInput(login, form);
                if (!activePassword) {
                  observer.disconnect();
                  if (window.__zenLoginObserver === observer) window.__zenLoginObserver = null;
                  host.remove();
                  return;
                }
                setValue(usernameInput(login, form, activePassword), login.username);
                setValue(activePassword, login.password);
                observer.disconnect();
                if (window.__zenLoginObserver === observer) window.__zenLoginObserver = null;
                host.remove();
              });
              options.appendChild(button);
            });
            card.appendChild(options);
            shadow.appendChild(card);
            document.documentElement.appendChild(host);
          }

          showOffer();
          var observer = new MutationObserver(showOffer);
          window.__zenLoginObserver = observer;
          observer.observe(document.documentElement, { childList: true, subtree: true });
          setTimeout(function() {
            observer.disconnect();
            if (window.__zenLoginObserver === observer) window.__zenLoginObserver = null;
          }, 30000);
        })(__LOGINS__, __TITLE__);
    """.trimIndent()
}
