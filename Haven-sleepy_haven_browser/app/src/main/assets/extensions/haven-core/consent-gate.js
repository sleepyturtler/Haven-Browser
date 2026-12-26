/* Asks the app whether cookie banners are to be refused here, then runs autoconsent. */
browser.runtime.sendNativeMessage("haven", { type: "consent.check" }).then(
  function (on) { if (on === true) havenAutoconsent(); },
  function () {}
);
