// @vitest-environment node
import { readdirSync, readFileSync } from "node:fs";
import path from "node:path";
import { expect, it } from "vitest";
import {
  loadsWithLink,
  preloadedFiles,
  withImports,
  withoutStartFile,
} from "./preloads.ts";

// As Vite 8.4.4 wrote it into the file with the scanner button.
const BUILT =
  'const __vite__mapDeps=(i,m=__vite__mapDeps,d=(m.f||(m.f=["assets/QrScanner-TEST.js","assets/index-TEST_0-a.js","assets/index-TEST.css"])))=>i.map(i=>d[i]);\nimport{a}from"./index-TEST_0-a.js";';

it("takes the start file out, and nothing else", () => {
  expect(
    withoutStartFile([
      "assets/QrScanner-TEST.js",
      "assets/index-TEST_0-a.js",
      "assets/rolldown-runtime-TEST.js",
    ]),
  ).toEqual(["assets/QrScanner-TEST.js", "assets/rolldown-runtime-TEST.js"]);
});

it("finds the planted start file in the list of a built file", () => {
  expect(preloadedFiles(BUILT)).toEqual([
    "assets/QrScanner-TEST.js",
    "assets/index-TEST_0-a.js",
    "assets/index-TEST.css",
  ]);
});

it("a file without a list has no such file", () => {
  expect(preloadedFiles('import{a}from"./index-TEST.js";a.f=[1];')).toEqual([]);
});

/** The helper as Vite has it now. It is a text inside of a file whose name can change. */
function helperOfVite(): string {
  const folder = path.resolve(
    import.meta.dirname,
    "../node_modules/vite/dist/node/chunks",
  );
  for (const name of readdirSync(folder)) {
    const code = readFileSync(path.join(folder, name), "utf8");
    const start = code.indexOf("function preload(baseModule");
    if (start >= 0) {
      return code.slice(
        start,
        code.indexOf("\nfunction getPreloadCode", start),
      );
    }
  }
  throw new Error("Vite has no helper");
}

it("the helper of Vite imports the programs and keeps the links for styles", () => {
  const before = helperOfVite();
  expect(before).toContain("scriptRel");
  const after = withImports(before);
  expect(after).toContain("import(/* @vite-ignore */ dep.href)");
  expect(after).toContain('link.rel = "stylesheet";');
  expect(after).not.toContain("scriptRel");
  expect(after).not.toContain("link.as");
});

it.each([
  ["another start", "preloadOnce(seen", "loadOnce(seen"],
  ["another link", "link.rel = isCss", "link.rel = isStyle"],
])("refuses %s of the helper", (_, before, after) => {
  const changed = helperOfVite().replace(before, after);
  expect(changed).toContain(after);
  expect(() => withImports(changed)).toThrow("The early load of Vite is new");
});

it("finds the planted link in a built file, and not the one of React", () => {
  const built =
    'const e=document.createElement("link").relList;e&&e.supports&&e.supports("modulepreload")?"modulepreload":"preload";';
  expect(loadsWithLink(built)).toBe(true);
  expect(loadsWithLink("e.supports(`modulepreload`)")).toBe(true);
  expect(loadsWithLink("'link[rel=\"modulepreload\"]'")).toBe(false);
});
