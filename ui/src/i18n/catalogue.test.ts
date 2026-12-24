// @vitest-environment node
import { globSync, readFileSync } from "node:fs";
import path from "node:path";
import { describe, expect, it } from "vitest";
import {
  catalogueProblems,
  codeKeys,
  codeProblems,
  promiseProblems,
  unknownKeys,
} from "../test/catalogueProblems";

const SOURCE = path.resolve(import.meta.dirname, "..");

function read(file: string): string {
  return readFileSync(path.join(SOURCE, file), "utf8");
}

const en = read("i18n/locales/en.po");
const de = read("i18n/locales/de.po");
const readme = read("../../docs/spec/README.md");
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

describe("T-ARC-24 each code of the README has a text in both languages", () => {
  it("in the real files", () => {
    expect(codeProblems(readme, en, de)).toEqual([]);
  });

  it("reads the first and the last code of each list", () => {
    expect(codeKeys(readme)).toEqual(
      expect.arrayContaining([
        "error.malformed_request",
        "error.login_required",
        "error.login_service_unavailable",
        "failure.virus_found",
        "failure.internal_error",
        "field_error.required",
        "field_error.not_allowed",
      ]),
    );
  });

  it("finds planted faults", () => {
    const lists = [
      "Field codes: `test_field`.",
      "### 11.2 TEST",
      "| 400 or 499 | `test_error` | TEST |",
      "### 10.3 TEST",
      "| `test_failure` | no | `test_other` |",
      "## TEST",
      "| `test_after` | TEST |",
    ];
    const planted = `\n${lists.join("\n")}\n`;
    const keys = [
      "error.network",
      "error.test_error",
      "failure.test_failure",
      "field_error.test_field",
    ];
    const all = keys.map((key) => entry(key, "TEST")).join("");
    expect(codeKeys(planted)).toEqual(keys);
    expect(codeProblems(planted, all, all)).toEqual([]);
    expect(
      codeProblems(planted, all, all.replace("test_error", "test_old")),
    ).toEqual([
      "de: error.test_error has no text",
      "de: error.test_old is no code of the README",
    ]);
    expect(() => codeKeys("TEST")).toThrow(/^No field codes$/);
    expect(() => codeKeys(planted.replace("11.2", "11.9"))).toThrow(
      /^No codes after/,
    );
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
