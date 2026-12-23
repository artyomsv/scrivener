// Records each violation of the Content-Security-Policy with its likely cause.
window.cspLog = [];
document.addEventListener('securitypolicyviolation', (event) => {
  const target = event.target instanceof Element ? event.target : null;
  window.cspLog.push({
    directive: event.effectiveDirective,
    blocked: event.blockedURI,
    source: event.sourceFile,
    line: event.lineNumber,
    sample: event.sample,
    element: target ? `${target.localName}#${target.id}` : '',
    text: target?.localName === 'style' ? target.textContent : '',
  });
  document.getElementById('csp-count').textContent = String(window.cspLog.length);
  document.getElementById('csp-log').textContent = JSON.stringify(window.cspLog, null, 2);
});
