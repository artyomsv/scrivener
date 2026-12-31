// Trial, never merge. Writes down when Playwright sends and when the browser answers, and can make all
// messages slow that are no input. A key goes to the browser on another way than the other messages.
import { readFileSync, writeFileSync } from "node:fs";
const file = "node_modules/playwright-core/lib/coreBundle.js";
let text = readFileSync(file, "utf8");
const head = `
globalThis.__trialLog = [];
globalThis.__trialSend = async (method, params, send) => {
  let slow = 0;
  try { slow = Number(require("node:fs").readFileSync("/tmp/TRIAL_SLOW", "utf8")); } catch {}
  const short = method.replace(/^.*\\./, "");
  const isWatched = short === "setInterceptFileChooserDialog" || short === "dispatchKeyEvent";
  const note = (what) => {
    if (isWatched) globalThis.__trialLog.push([performance.now(), what, short, String(params?.type ?? params?.enabled), String(params?.key ?? "")]);
  };
  if (slow > 0 && !/^Input\\.|dispatchKeyEvent|dispatchMouse/.test(method)) await new Promise((r) => setTimeout(r, slow));
  note("sent");
  try { return await send(); } finally { note("answered"); }
};
`;
let sends = 0;
text = text.replaceAll("async send(method2, params2) {", (all) => {
  sends += 1;
  return `async send(method2, params2) { return globalThis.__trialSend(method2, params2, () => this.__send(method2, params2)); }
      async __send(method2, params2) {`;
});
let opened = 0;
text = text.replaceAll(/async _onFileChooserOpened\((\w+)\) \{/g, (all) => {
  opened += 1;
  return `${all} globalThis.__trialLog.push([performance.now(), "event", "fileChooserOpened", "", ""]);`;
});
if (sends < 4 || opened < 4) throw new Error(`nothing patched: ${sends} ${opened}`);
const strict = text.startsWith('"use strict";') ? '"use strict";' : "";
writeFileSync(file, strict + head + text.slice(strict.length));
console.log(`patched: ${sends} sends, ${opened} events`);
