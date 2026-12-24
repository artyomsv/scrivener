// @vitest-environment node
import { globSync, readFileSync } from "node:fs";
import path from "node:path";
import { describe, expect, it } from "vitest";
import {
  catalogueProblems,
  promiseProblems,
  unknownKeys,
} from "../test/catalogueProblems";

const SOURCE = path.resolve(import.meta.dirname, "..");

function read(file: string): string {
  return readFileSync(path.join(SOURCE, file), "utf8");
}

const en = read("i18n/locales/en.po");
const de = read("i18n/locales/de.po");
const codeFiles = globSync("**/*.{ts,tsx}", { cwd: SOURCE }).filter(
  (file) => !file.includes(".test.") && !/^test[\\/]/.test(file),
);

function entry(key: string, text: string): string {
  return `msgid "${key}"\nmsgstr "${text}"\n\n`;
}

describe("T-ARC-24 both languages have the same keys", () => {
  it("in the real files", () => {
    expect(catalogueProblems(en, de)).toEqual([]);
  });

  it("finds planted faults", () => {
    const start = 'msgid ""\nmsgstr ""\n"Language: TEST\\n"\n\n';
    const good = start + entry("test.a", "TEST");
    const problems = (enFile: string, deFile: string): string[] =>
      catalogueProblems(enFile, deFile);

    expect(problems(good, good)).toEqual([]);
    expect(problems(good + entry("test.b", "TEST"), good)).toEqual([
      "de: test.b has no text",
    ]);
    expect(problems(good, good + entry("test.b", "TEST"))).toEqual([
      "en: test.b has no text",
    ]);
    expect(problems(good, start + entry("test.a", ""))).toEqual([
      "de: test.a has no text",
    ]);
    expect(problems(good, good + entry("test.a", "TEST"))).toEqual([
      "de: test.a is there twice",
    ]);
    expect(problems(good, start + entry("test.a", "TEST groß"))).toEqual([
      'de: test.a has "ß"',
    ]);
    const text = start + entry("TEST text", "TEST");
    expect(problems(text, text)).toEqual(["TEST text is no good key"]);
  });
});

describe("a key in the code has a text", () => {
  it("in the real files", () => {
    const code = codeFiles.map(read).join("\n");
    expect(code).toContain('text("app.name")');
    expect(unknownKeys(code, en)).toEqual([]);
  });

  it("finds a planted key", () => {
    expect(unknownKeys('text("test.none"); text("app.name")', en)).toEqual([
      "test.none",
    ]);
  });
});

describe("T-ARC-26 no text makes a forbidden promise", () => {
  it("in the real files", () => {
    const files = ["i18n/locales/en.po", "i18n/locales/de.po", ...codeFiles];
    expect(files.flatMap((file) => promiseProblems(file, read(file)))).toEqual(
      [],
    );
  });

  it.each([
    "This is zero knowledge.",
    "Zero-Knowledge",
    "Your files are end-to-end encrypted.",
    "Ihre Dokumente sind Ende-zu-Ende-verschlüsselt.",
    "We are certified.",
    "Wir sind zertifiziert.",
    "FINMA compliant",
    "Nobody can ever see your data.",
    "Niemand kann Ihre Daten sehen.",
    'msgstr ""\n"This is zero "\n"knowledge."',
  ])("finds: %s", (text) => {
    expect(promiseProblems("TEST", text)).toHaveLength(1);
  });
});
