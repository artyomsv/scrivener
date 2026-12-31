// @vitest-environment node
import { expect, it } from "vitest";
import { preloadedFiles, withoutStartFile } from "./preloads.ts";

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
