import { describe, expect, test } from "vitest";
import { isRefusalLine } from "./fixtures/refusalLine.ts";

const APP = "https://test.invalid";
const REFUSAL = { path: /^\/assets\/TEST-[^/]*\.js$/, status: 404 };
const FILE = `${APP}/assets/TEST-1.js`;

const answer = (status: number, url = FILE, type = "error") => ({
  type,
  text: `Failed to load resource: the server responded with a status of ${String(status)} (TEST)`,
  url,
});

const script = (source: string, type = "warning") => ({
  type,
  text: `[JavaScript Warning: "Loading failed for the module with source “${source}”." {file: "${APP}/TEST" line: 13}]`,
  url: `${APP}/TEST`,
});

describe("the line of an answer that a test wants", () => {
  test.each([
    ["Chromium and WebKit", answer(404)],
    ["Firefox", script(FILE)],
  ])("%s", (_, line) => {
    expect(isRefusalLine(line, REFUSAL, APP)).toBe(true);
  });

  test.each([
    ["another status", answer(500)],
    ["another file", answer(404, `${APP}/assets/other.js`)],
    ["another origin", answer(404, "https://other.invalid/assets/TEST-1.js")],
    ["no address", answer(404, "")],
    ["another kind of line", answer(404, FILE, "warning")],
    ["another script", script(`${APP}/assets/other.js`)],
    [
      "a script of another origin",
      script("https://other.invalid/assets/TEST-1.js"),
    ],
    ["a script line of another kind", script(FILE, "error")],
    ["another text", { type: "warning", text: "TEST", url: FILE }],
  ])("not %s", (_, line) => {
    expect(isRefusalLine(line, REFUSAL, APP)).toBe(false);
  });
});
