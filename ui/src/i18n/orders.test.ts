// @vitest-environment node
import { readdirSync, readFileSync } from "node:fs";
import path from "node:path";
import PO from "pofile";
import { describe, expect, it } from "vitest";
import { LANGUAGES } from "./language";

// Part 08, page P02: no text tells a person to delete a code or to destroy a paper before a new one has
// opened the vault. A person who does it too early can lose the vault.
// The limit of this test: it knows words, not meanings. An order that has none of these words in both
// languages passes. So a person still reads each new text.

const ENDING = {
  en: /delet|destroy|remov|discard|throw|eras|shred|tear|burn|get rid|useless|of no use|not need|overwrit|replac|\bbin\b/i,
  de: /l[öo]sch|vernicht|zerst[öo]r|zerrei|w[eio]rf|entfern|verbrenn|schredder|nützt|nutzlos|wertlos|entsorg|nicht mehr brauch|überschreib|ungültig|papierkorb/i,
};

/** A word can hide a soft hyphen, which only shows where it may break. */
function hasOrder(language: keyof typeof ENDING, words: string): boolean {
  return ENDING[language].test(words.replaceAll("\u00AD", ""));
}

/**
 * A person who writes the key by hand can leave out the number. So no sentence may end a paper because it
 * has none.
 */
const NO_NUMBER = {
  en: /(?:no|without a) number/i,
  de: /(?:keine|ohne) nummer/i,
};

function endsWithoutNumber(
  language: keyof typeof ENDING,
  words: string,
): boolean {
  return words
    .split(/(?<=[.?!])\s/)
    .some(
      (sentence) =>
        hasOrder(language, sentence) && NO_NUMBER[language].test(sentence),
    );
}

/** The files of the pages that show this text. */
function filesWith(key: string): string[] {
  return ["setup", "unlock"].flatMap((page) => {
    const folder = path.join(import.meta.dirname, "../app", page);
    return readdirSync(folder)
      .filter((file) => /(?<!\.test)\.tsx?$/.test(file))
      .filter((file) =>
        readFileSync(path.join(folder, file), "utf8").includes(`"${key}"`),
      );
  });
}

/** The keys with such a word. A new one needs a reason here. */
const PERMITTED = {
  "setup.code_gone_text": "the app deletes the empty vault, not the person",
  "setup.ended_text": "the app deletes the empty vault, not the person",
  "setup.code_lost_text": "the app deletes the empty vault, not the person",
  "setup.why_new_key_text": "the app throws the key away, not the person",
  "setup.older_code":
    "step 4: only after the person has opened the vault with the other code",
  "setup.older_papers":
    "step 6: the new key has passed its test, and the text names its paper",
};

function textsOf(language: keyof typeof ENDING): Map<string, string> {
  const texts = ["setup", "unlock"].flatMap((group) => {
    const file = `locales/${language}/${group}Texts.po`;
    const po = readFileSync(path.join(import.meta.dirname, file), "utf8");
    return PO.parse(po).items.map(
      ({ msgid, msgstr }) => [msgid, msgstr.join(" ")] as const,
    );
  });
  return new Map(texts);
}

function found(language: keyof typeof ENDING): string[] {
  return [...textsOf(language)]
    .filter(([, words]) => hasOrder(language, words))
    .map(([key]) => key)
    .sort();
}

describe.each(LANGUAGES)("the set-up and the unlock page in %s", (language) => {
  // Both languages have the same list. So a word that is missing in one of them is found by the other.
  it("have an order to end a code or a paper only where it is safe", () => {
    expect(textsOf(language).size).toBeGreaterThan(100);
    expect(found(language)).toEqual(Object.keys(PERMITTED).sort());
  });

  it("end no paper because it has no number", () => {
    const wrong = [...textsOf(language)].filter(([, words]) =>
      endsWithoutNumber(language, words),
    );
    expect(wrong).toEqual([]);
    expect(textsOf(language).get("setup.keep_both")).toMatch(
      NO_NUMBER[language],
    );
  });
});

// LastSteps.test.tsx looks at the steps in the page.
it.each([
  ["setup.older_code", "keySteps.tsx"],
  ["setup.older_papers", "lastSteps.tsx"],
])("shows the order %s only in %s", (key, file) => {
  expect(filesWith(key)).toEqual([file]);
});

it.each([
  ["en", "Destroy an older paper: its number is lower, or it has no number."],
  [
    "de",
    "Vernichten Sie ein älteres Papier: Seine Nummer ist kleiner, oder es hat keine Nummer.",
  ],
] as const)(
  "finds the old order for a paper without a number: %s",
  (language, order) => {
    expect(endsWithoutNumber(language, order)).toBe(true);
  },
);

it.each([
  ["en", "A code that you saved before is of no use now."],
  ["en", "Then tear up the paper."],
  ["de", "Löschen Sie ihn dort, wo Sie ihn gespeichert haben."],
  ["de", "Werfen Sie das Papier weg."],
  ["en", "Overwrite the old entry."],
  ["en", "Replace the old code."],
  ["en", "Put the paper in the bin."],
  ["de", "Überschreiben Sie den alten Eintrag."],
  ["de", "Das ältere Papier ist ungültig."],
  ["de", "Ver\u00ADnichten Sie das Papier."],
] as const)("finds a planted order: %s, %s", (language, order) => {
  expect(hasOrder(language, order)).toBe(true);
});
