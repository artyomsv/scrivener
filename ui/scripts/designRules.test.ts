// @vitest-environment node
import { expect, it } from "vitest";
import { designProblems } from "./designRules.ts";
import type { Files } from "./files.ts";

const PAGE = "TEST component page";
const HTML =
  '<script src="/theme.js"></script><script type="module" src="/a.js"></script>';

function files(changes: Record<string, string | null> = {}): Files {
  const all: Record<string, string | null> = {
    "index.html": HTML,
    "theme.js": "TEST",
    "licences/archivo.txt": "TEST",
    "licences/martian-mono.txt": "TEST",
    "assets/a.woff2": "TEST",
    ...changes,
  };
  return new Map(
    Object.entries(all).flatMap(([name, content]) =>
      content === null ? [] : [[name, Buffer.from(content)] as const],
    ),
  );
}

const source = files();
const componentPage = files({ "assets/b.js": PAGE });

it("accepts a good build", () => {
  expect(designProblems(files(), source, componentPage)).toEqual([]);
});

const FAULTS: [changes: Record<string, string | null>, problem: string][] = [
  [{ "assets/b.js": `"${PAGE}"` }, "assets/b.js: the component page"],
  [{ "assets/a.css": "/* TEST-ONLY */" }, "assets/a.css: the mark TEST-ONLY"],
  [{ "assets/a.woff2": null }, "0 fonts and not 1 to 3"],
  [{ "b.woff2": "", "c.woff2": "", "d.woff2": "" }, "4 fonts and not 1 to 3"],
  [
    { "assets/a.woff2": "0".repeat(150_001) },
    "150001 bytes of fonts, max 150000",
  ],
  [{ "licences/archivo.txt": null }, "licences/archivo.txt is missing"],
  [{ "theme.js": null }, "theme.js is missing"],
  [
    { "index.html": '<script type="module" src="/a.js"></script>' },
    "index.html does not load theme.js before the app",
  ],
];

it.each(FAULTS)("finds the planted fault %j", (changes, problem) => {
  expect(designProblems(files(changes), source, componentPage)).toEqual([
    problem,
  ]);
});

it("finds a placeholder that the build dropped with the comments", () => {
  const planted = files({ "tokens.css": "/* TEST-ONLY */" });
  expect(designProblems(files(), planted, componentPage)).toEqual([
    "tokens.css: the mark TEST-ONLY",
  ]);
});

it("finds a search that proves nothing", () => {
  expect(designProblems(files(), source, files())).toEqual([
    `the build of the component page has no "${PAGE}"`,
  ]);
});
