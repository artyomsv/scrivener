'use strict';
// Loaded first on each page. Keeps the violations of the Content-Security-Policy that this page saw.
// An address is made short, so that a result never names an extension, a host or the text of a field.
(() => {
  const PLANTED = 'planted-style';
  const events = [];
  let planted = 0;

  function place(address) {
    if (!address) return 'unknown';
    if (/extension(:|$)/i.test(address)) return 'a browser extension';
    if (address.startsWith(location.origin)) {
      return new URL(address).pathname.split('/').pop() || 'start page';
    }
    return /^(https?|wss?)\b/i.test(address) ? 'another website' : address.slice(0, 24);
  }

  function entry(directive, blocked, source, line, element) {
    return { directive, blocked: place(blocked), source: place(source), line: line || 0, element };
  }

  window.addEventListener(
    'securitypolicyviolation',
    (event) => {
      const target = event.target instanceof Element ? event.target : null;
      if (target?.id === PLANTED) {
        planted++;
        return;
      }
      const element = target ? target.localName : 'page';
      events.push(
        entry(event.effectiveDirective, event.blockedURI, event.sourceFile, event.lineNumber, element),
      );
    },
    true,
  );

  // Some browsers also keep the violations from before this script.
  if ('ReportingObserver' in window) {
    const observer = new ReportingObserver(() => {}, { types: ['csp-violation'], buffered: true });
    observer.observe();
    for (const { body } of observer.takeRecords()) {
      events.push(
        entry(body.effectiveDirective, body.blockedURL, body.sourceFile, body.lineNumber, 'page'),
      );
    }
    observer.disconnect();
  }

  window.cspLog = {
    all: () => [...events],
    // Plants one forbidden style and says if the listener heard it. It is not counted.
    async hearsPlanted() {
      planted = 0;
      const style = document.createElement('style');
      style.id = PLANTED;
      style.textContent = '#planted-nothing{color:red}';
      document.head.append(style);
      for (let i = 0; i < 20 && planted === 0; i++) {
        await new Promise((done) => setTimeout(done, 50));
      }
      style.remove();
      return planted === 1;
    },
  };
})();
