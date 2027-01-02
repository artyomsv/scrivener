// @vitest-environment node
import { readFileSync } from "node:fs";
import path from "node:path";
import PO from "pofile";
import { describe, expect, it } from "vitest";
import { NOT_INSIDE } from "./ExportFacts";

// The page and README.txt in part 1 of each export name the same gaps (part 08, P26). The service tests
// compare README.txt with what the vault really has, so a gap that only the page forgets is red here.

const ROOT = path.resolve(import.meta.dirname, "../../../..");
const README =
  "vault-service/src/main/resources/docvault/service/export/README.txt";

/** The start of the list, and for each point a word that both texts have. */
const WORDS = {
  en: [
    "NOT in this export are:",
    ["text", "returns", "vault", "persons", "years", "same paper"],
    ["newer value", "names that you gave", "login"],
  ],
  de: [
    "NICHT in diesem Export sind:",
    ["gelesene Text", "Erklärungen", "Tresors", "Personen", "Jahre"],
    ["dasselbe Papier", "neuere", "Schlüsseln gegeben", "Anmeldung"],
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
  const [start, first, rest] = WORDS[language];
  const words = [...first, ...rest];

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

// An upload that is blocked or damaged is in no plan, so no missing.csv names it (part 05, section 18.2). Only
// this number of README.txt and export.json tell of it.
describe.each([
  ["en", "Uploads without an original", "WHEN AN ORIGINAL IS MISSING"],
  ["de", "Uploads ohne Original", "WENN EIN ORIGINAL FEHLT"],
] as const)("a file that is missing: %s", (language, number, title) => {
  it("is found with the number and the section that the page names", () => {
    const lines = read(README).split("\n");
    const counted = lines.filter((line) => line.endsWith(" {missing}"));
    expect(counted.map((line) => line.split(":")[0])).toContain(number);
    expect(lines).toContain(`3. ${title}`);
    const text = textsOf(language);
    expect(text("export.missing_number")).toContain(number);
    expect(text("export.missing_number")).toContain("README.txt");
    expect(text("export.missing_file")).toContain("missing.csv");
    expect(text("export.missing_what_now")).toMatch(/(section|Abschnitt) 3 /);
  });
});
