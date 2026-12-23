// Three violations on purpose. They prove that the listener and the browser work.
const style = document.createElement('style');
style.id = 'planted';
style.textContent = 'body { --planted: 1; }';
document.head.append(style);

function attempt(action: () => void): void {
  try {
    action();
  } catch {
    // The browser refused it. The listener has the record.
  }
}

attempt(() => {
  document.createElement('div').innerHTML = '<b>TEST</b>';
});
attempt(() => {
  new Function('return 1')();
});

export {};
