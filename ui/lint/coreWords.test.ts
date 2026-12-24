// @vitest-environment node
import { globSync, readFileSync } from "node:fs";
import path from "node:path";
import { expect, it } from "vitest";
import { coreWords } from "./coreWords";

const SOURCE = path.resolve(import.meta.dirname, "../src");

it("no core folder of ui holds a tax word", () => {
  const files = globSync("**/*.*", { cwd: SOURCE });
  expect(files.map((file) => file.replaceAll("\\", "/"))).toEqual(
    expect.arrayContaining(["app/main.tsx", "i18n/locales/de.po"]),
  );
  const found = files.flatMap((file) =>
    coreWords(file, readFileSync(path.join(SOURCE, file), "utf8")),
  );
  expect(found).toEqual([]);
});

it.each([
  ["app/TestA.ts", "\nconst taxYear = 0;", "app/TestA.ts:2"],
  ["app/TestA.ts", 'const a = "Steuern";', "app/TestA.ts:1"],
  ["app/TestA.ts", 'const a = "ch-zh-tax";', "app/TestA.ts:1"],
  ["app/TestA.ts", 'const a = "Zürich";', "app/TestA.ts:1"],
  ["app/TestA.ts", 'const a = "eCH-0196";', "app/TestA.ts:1"],
  ["features/tax/TestA.ts", "", "features/tax/TestA.ts:0"],
  ["i18n/locales/en.po", 'msgid "test.tax"', "i18n/locales/en.po:1"],
])("finds a planted word in %s: %s", (file, content, place) => {
  expect(coreWords(file, content)).toEqual([place]);
});

it.each([
  ["packs/ch-zh-tax/TestA.ts", "const tax = 0;"],
  ["app/TestA.ts", "const syntax = 0;"],
  ["i18n/locales/en.po", 'msgid "test.a"\nmsgstr ""\n"TEST tax"'],
])("permits in %s: %s", (file, content) => {
  expect(coreWords(file, content)).toEqual([]);
});
