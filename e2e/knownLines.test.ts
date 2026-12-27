import { expect, it } from "vitest";
import { isKnownLine } from "./fixtures/knownLines.ts";

const ISOLATED = {
  kind: "console",
  detail:
    "warning: This document is not cross-origin isolated because the Cross-Origin-Embedder-Policy header is missing (it must be 'require-corp'). window.crossOriginIsolated is false and SharedArrayBuffer is unavailable.",
};
const STYLE_LINE = {
  kind: "console",
  detail:
    "error: Refused to apply a stylesheet because its hash, its nonce, or 'unsafe-inline' does not appear in the style-src directive of the Content Security Policy.",
};
const STYLE_EVENT = { kind: "CSP", detail: "style-src-elem blocked inline" };
const FORCED = {
  kind: "console",
  detail:
    'warning: [JavaScript Warning: "Layout was forced before the page was fully loaded. If stylesheets are not yet loaded this may cause a flash of unstyled content." {file: "debugger eval code" line: 401}]',
};
const BOUNCE = {
  kind: "console",
  detail:
    'warning: [JavaScript Warning: "“app.localhost” has been classified as a bounce tracker. If it does not receive user activation within the next 3,600 seconds it will have its state purged."]',
};
const ALL = [ISOLATED, STYLE_LINE, STYLE_EVENT];

function known(browserName: string, isPicture: boolean) {
  return [FORCED, BOUNCE, ...ALL].filter((line) =>
    isKnownLine(line, { browserName, isPicture }),
  );
}

it("knows the lines about a style only while the test takes a picture", () => {
  expect(known("webkit", true)).toEqual(ALL);
  expect(known("webkit", false)).toEqual([ISOLATED]);
});

it("knows no line of another browser", () => {
  expect(known("firefox", true)).toEqual([FORCED, BOUNCE]);
  for (const browser of ["chromium", ""]) {
    expect(known(browser, true)).toEqual([]);
  }
});

it("finds each planted other line", () => {
  const moment = { browserName: "webkit", isPicture: true };
  for (const line of [
    ...ALL.map((each) => ({ ...each, detail: `${each.detail} TEST` })),
    ...ALL.map((each) => ({ ...each, detail: each.detail.slice(0, -1) })),
    { ...ISOLATED, kind: "CSP" },
    { kind: "CSP", detail: "script-src-elem blocked inline" },
    { kind: "CSP", detail: "style-src-attr blocked inline" },
    { kind: "console", detail: "warning: TEST" },
  ]) {
    expect(isKnownLine(line, moment)).toBe(false);
  }
  // The same warning about a script of the app.
  const detail = FORCED.detail.replace(
    "debugger eval code",
    "https://app.localhost/assets/TEST.js",
  );
  expect(detail).not.toBe(FORCED.detail);
  const inFirefox = { browserName: "firefox", isPicture: false };
  expect(isKnownLine({ ...FORCED, detail }, inFirefox)).toBe(false);
  // The same warning about another host.
  const other = BOUNCE.detail.replace("app.localhost", "id.localhost");
  expect(other).not.toBe(BOUNCE.detail);
  expect(isKnownLine({ ...BOUNCE, detail: other }, inFirefox)).toBe(false);
});
