/*
 * Haven Core event page: loads the heavy Reader/AI libraries only when a page
 * asks for reader extraction, instead of parsing them at document_start on
 * every navigation.
 */
"use strict";

browser.runtime.onMessage.addListener(function (msg, sender) {
  if (!msg || msg.type !== "haven.loadReader" || !sender || !sender.tab) return;
  var tabId = sender.tab.id;
  return browser.tabs.executeScript(tabId, { file: "Readability.js", runAt: "document_start" })
    .then(function () {
      return browser.tabs.executeScript(tabId, { file: "turndown.js", runAt: "document_start" });
    })
    .then(function () { return { ok: true }; })
    .catch(function () { return { ok: false }; });
});
