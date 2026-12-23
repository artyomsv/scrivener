'use strict';
// Loaded first on each page. Keeps the violations of the Content-Security-Policy that this page saw.
// An address is made short, so that a result never names an extension, a host or the text of a field.
(() => {
  const PLANTED = 'planted-style';
  const events = [];
  const plantedKeys = new Set();
  let reports = [];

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

  const key = (item) => [item.directive, item.blocked, item.source, item.line].join('|');

  window.addEventListener(
    'securitypolicyviolation',
    (event) => {
      const target = event.target instanceof Element ? event.target : null;
      const item = entry(
        event.effectiveDirective,
        event.blockedURI,
        event.sourceFile,
        event.lineNumber,
        target ? target.localName : 'page',
      );
      if (target?.id === PLANTED) plantedKeys.add(key(item));
      else events.push(item);
    },
    true,
  );

  // Some browsers also keep the violations from before this script.
  let observer;
  if ('ReportingObserver' in window) {
    observer = new ReportingObserver((list) => (reports = reports.concat(list)), {
      types: ['csp-violation'],
      buffered: true,
    });
    observer.observe();
  }

  window.cspLog = {
    all() {
      reports = reports.concat(observer?.takeRecords() ?? []);
      const known = new Set([...plantedKeys, ...events.map(key)]);
      const early = reports
        .map(({ body }) =>
          entry(body.effectiveDirective, body.blockedURL, body.sourceFile, body.lineNumber, 'page'),
        )
        .filter((item) => !known.has(key(item)));
      return [...events, ...early];
    },
    // Plants one forbidden style and says if the listener heard it. It is not counted.
    async hearsPlanted() {
      plantedKeys.clear();
      const style = document.createElement('style');
      style.id = PLANTED;
      style.textContent = '#planted-nothing{color:red}';
      document.head.append(style);
      for (let i = 0; i < 20 && plantedKeys.size === 0; i++) {
        await new Promise((done) => setTimeout(done, 50));
      }
      style.remove();
      return plantedKeys.size === 1;
    },
  };
})();
