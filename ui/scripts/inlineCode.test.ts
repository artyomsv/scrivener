// @vitest-environment node
import { readFileSync } from "node:fs";
import path from "node:path";
import { expect, it } from "vitest";
import { inlineCode } from "./inlineCode.ts";

it("index.html holds no inline script and no inline style", () => {
  const file = path.resolve(import.meta.dirname, "../index.html");
  expect(inlineCode(readFileSync(file, "utf8"))).toEqual([]);
});

it.each([
  ["<script>1</script>", "a script without src"],
  ["<style>p {}</style>", "a style element"],
  ['<p style="top: 0"></p>', "the attribute style of p"],
  ['<p onclick="1"></p>', "the attribute onclick of p"],
  ['<a href="javascript:1"></a>', "an address with code in href of a"],
])("finds the planted fault %s", (html, problem) => {
  expect(inlineCode(html)).toEqual([problem]);
});
