// @vitest-environment node
import { readFileSync } from "node:fs";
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
});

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
