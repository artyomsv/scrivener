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
const ALL = [ISOLATED, STYLE_LINE, STYLE_EVENT];

function known(browser: string, isPicture: boolean) {
  return ALL.filter((line) => isKnownLine(line, { browser, isPicture }));
}

it("knows the lines about a style only while the test takes a picture", () => {
  expect(known("webkit", true)).toEqual(ALL);
  expect(known("webkit", false)).toEqual([ISOLATED]);
});

it("knows no line of another browser", () => {
  for (const browser of ["chromium", "firefox", ""]) {
    expect(known(browser, true)).toEqual([]);
  }
});

it("finds each planted other line", () => {
  const moment = { browser: "webkit", isPicture: true };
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
});
