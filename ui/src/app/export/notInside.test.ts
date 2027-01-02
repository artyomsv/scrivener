// @vitest-environment node
import { readFileSync } from "node:fs";
import path from "node:path";
import PO from "pofile";
import { describe, expect, it } from "vitest";
import { INSIDE, NOT_INSIDE } from "./ExportFacts";

// The page and README.txt in part 1 of each export name the same gaps (part 08, P26). The service tests
// compare README.txt with what the vault really has, so a gap that only the page forgets is red here.

const ROOT = path.resolve(import.meta.dirname, "../../../..");
const README =
  "vault-service/src/main/resources/docvault/service/export/README.txt";

/** The start of the list, and for each point a word that both texts have. */
const WORDS = {
  en: ["NOT in this export are:", ["text", "returns", "reading of", "login"]],
  de: [
    "NICHT in diesem Export sind:",
    ["gelesene Text", "Erklärungen", "das Lesen", "Anmeldung"],
  ],
} as const;

function read(file: string): string {
  return readFileSync(path.join(ROOT, file), "utf8").replaceAll("\r\n", "\n");
}

function pointsAfter(start: string): string[] {
  const list = read(README).split(`${start}\n\n`)[1]?.split("\n\n")[0] ?? "";
  return list
    .split(/^- /m)
    .slice(1)
    .map((point) => point.replaceAll(/\s+/g, " ").trim());
}

function textsOf(language: string): (key: string) => string {
  const { items } = PO.parse(
    read(`ui/src/i18n/locales/${language}/settingsTexts.po`),
  );
  return (key) =>
    items.find(({ msgid }) => msgid === key)?.msgstr.join("") ?? "";
}

describe.each(["en", "de"] as const)("what is not inside: %s", (language) => {
  const [start, words] = WORDS[language];

  it("has each point of README.txt, in the same order", () => {
    const texts = NOT_INSIDE.map(textsOf(language));
    const points = pointsAfter(start);
    expect(points).toHaveLength(NOT_INSIDE.length);
    const wanted = words.map((word) => [word, true, true]);
    const found = words.map((word, i) => [
      word,
      points[i]?.includes(word),
      texts[i]?.includes(word),
    ]);
    expect(found).toEqual(wanted);
  });
});

/** For each entry of the page the file that has it, and words that both texts have. */
const FILES: Record<
  "en" | "de",
  Record<string, readonly [string, ...string[]]>
> = {
  en: {
    "export.in_files": ["originals/", "your files"],
    "export.in_table": ["data/documents.csv", "document"],
    "export.in_vault": [
      "data/vault.csv",
      "persons",
      "years",
      "names of",
      "keys",
    ],
    "export.in_newer": ["data/vault.csv", "newer", "the same paper"],
    "export.in_log": ["data/access-log.csv", "access log"],
  },
  de: {
    "export.in_files": ["originals/", "ihre dateien"],
    "export.in_table": ["data/documents.csv", "dokument"],
    "export.in_vault": ["data/vault.csv", "personen", "jahre", "schlüssel"],
    "export.in_newer": ["data/vault.csv", "neuere", "dasselbe papier"],
    "export.in_log": ["data/access-log.csv", "zugriffsprotokoll"],
  },
};

describe.each(["en", "de"] as const)("what is inside: %s", (language) => {
  it("is in a file that README.txt explains", () => {
    const half = language === "de" ? 0 : 1;
    const readme = read(README).split("\nENGLISH\n")[half]?.toLowerCase() ?? "";
    const entries = Object.entries(FILES[language]);
    // README.txt does not name itself.
    expect([...entries.map(([key]) => key), "export.in_readme"]).toEqual(
      INSIDE.map(([, key]) => key),
    );
    const lost = entries.flatMap(([key, [file, ...words]]) => {
      const text = textsOf(language)(key).toLowerCase();
      return [
        ...words.filter((word) => !text.includes(word)),
        ...words.filter((word) => !readme.includes(word)),
        ...[file].filter((name) => !readme.includes(`\n${name} `)),
      ];
    });
    expect(lost).toEqual([]);
  });
});

// An upload that is blocked or damaged is in no plan, so no missing.csv names it (part 05, section 18.2). Only
// this number of README.txt and export.json tell of it. An entry that does not open is only in the other number.
describe.each([
  [
    "en",
    ["Uploads without an original", "Entries that do not open"],
    "WHEN AN ORIGINAL IS MISSING",
  ],
  [
    "de",
    ["Uploads ohne Original", "Einträge, die sich nicht öffnen"],
    "WENN EIN ORIGINAL FEHLT",
  ],
] as const)("a file that is missing: %s", (language, numbers, title) => {
  it("is found with the numbers and the section that the page names", () => {
    const lines = read(README).split("\n");
    const counted = lines
      .filter((line) => / \{(missing|unopened)\}$/.test(line))
      .map((line) => line.split(":")[0]);
    expect(lines).toContain(`3. ${title}`);
    const text = textsOf(language);
    for (const number of numbers) {
      expect(counted).toContain(number);
      expect(text("export.missing_number")).toContain(number);
    }
    expect(text("export.missing_number")).toContain("README.txt");
    expect(text("export.missing_file")).toContain("missing.csv");
    expect(text("export.missing_what_now")).toMatch(/(section|Abschnitt) 3 /);
  });
});
