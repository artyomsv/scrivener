// @vitest-environment node
import { readFileSync } from "node:fs";
import path from "node:path";
import { expect, it } from "vitest";
import { inlineCode } from "./inlineCode.ts";

it.each(["index.html", "components.html"])(
  "%s holds no inline code",
  (name) => {
    const file = path.resolve(import.meta.dirname, "..", name);
    expect(inlineCode(readFileSync(file, "utf8"))).toEqual([]);
  },
);

it.each([
  ["<script>1</script>", "a script without src"],
  ["<style>p {}</style>", "a style element"],
  ['<p style="top: 0"></p>', "the attribute style of p"],
  ['<p onclick="1"></p>', "the attribute onclick of p"],
  ['<a href="javascript:1"></a>', "an address with code in href of a"],
])("finds the planted fault %s", (html, problem) => {
  expect(inlineCode(html)).toEqual([problem]);
});
