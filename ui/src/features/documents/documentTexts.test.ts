import { beforeEach, describe, expect, it } from "vitest";
import type { DocumentView, ReadingState } from "../../api/generated";
import { i18n } from "../../i18n/i18n";
import { LANGUAGES } from "../../i18n/language";
import { loadTexts, switchLanguage } from "../../i18n/switchLanguage";
import {
  fileNameOf,
  fileWords,
  isUnreadable,
  nameOf,
  workKind,
  workWords,
} from "./documentTexts";

const STATES: readonly ReadingState[] = [
  "RECEIVING",
  "STORED",
  "READING",
  "SPLIT_REVIEW",
  "READ",
  "FAILED",
  "BLOCKED",
];

function row(part: Partial<DocumentView>): DocumentView {
  return {
    id: "TEST",
    version: 1,
    createdAt: "1970-01-01T00:00:00Z",
    ...part,
  };
}

describe("the name of a saved original", () => {
  it.each([
    ["TEST-letter", "application/pdf", "TEST-letter.pdf"],
    ["TEST-photo", "image/jpeg", "TEST-photo.jpg"],
    ["TEST-scan", "image/png", "TEST-scan.png"],
    // A person gave a name with an ending. It is not there twice.
    ["TEST-letter.PDF", "application/pdf", "TEST-letter.PDF"],
    ["TEST-photo.jpeg", "image/jpeg", "TEST-photo.jpeg"],
    // Another ending says nothing about the file.
    ["TEST-letter.txt", "application/pdf", "TEST-letter.txt.pdf"],
    ["TEST-other", "application/x-test", "TEST-other"],
  ])("%s of %s is %s", (name, mediaType, saved) => {
    expect(fileNameOf(row({ name, mediaType }))).toBe(saved);
  });
});

describe.each(LANGUAGES)("the words of a document in %s", (language) => {
  beforeEach(async () => {
    await loadTexts(["documents"]);
    await switchLanguage(language);
  });

  it("each reading state has its own words", () => {
    const words = STATES.map((readingState) =>
      fileWords(i18n.t, { readingState }),
    );
    // A key without its text stands there as the key.
    for (const each of words) expect(each).not.toMatch(/documents\./);
    expect(new Set(words).size).toBe(STATES.length);
  });

  it("a failed reading names its reason", () => {
    const plain = fileWords(i18n.t, { readingState: "FAILED" });
    const named = fileWords(i18n.t, {
      readingState: "FAILED",
      problem: "file_has_password",
    });
    expect(named).not.toBe(plain);
    expect(named).not.toMatch(/[{}]|failure\./);
  });

  it("a record that does not open has four texts: document or file, damaged or without its key", () => {
    const texts = [
      nameOf(i18n.t, row({ contentDamaged: true })),
      nameOf(i18n.t, row({ oldKeyMissing: true })),
      fileWords(i18n.t, { contentDamaged: true }),
      fileWords(i18n.t, { oldKeyMissing: true }),
    ];
    for (const each of texts) expect(each).not.toMatch(/documents\./);
    expect(new Set(texts).size).toBe(4);
    expect(
      nameOf(i18n.t, row({ name: "TEST-kept", contentDamaged: true })),
    ).toBe("TEST-kept");
  });

  it("the line of the work names only the kinds that are there", () => {
    const words = workWords(i18n.t, [
      { readingState: "READING" },
      { readingState: "STORED" },
      { readingState: "STORED" },
    ]);
    expect(words.split(", ")).toHaveLength(2);
    expect(words).toMatch(/^1 .*, 2 /);
  });
});

it("nobody may write over a record that does not open", () => {
  expect(isUnreadable(row({}))).toBe(false);
  expect(isUnreadable(row({ contentDamaged: true }))).toBe(true);
  expect(isUnreadable(row({ oldKeyMissing: true }))).toBe(true);
});

it("a file on its way and a read file are not in work", () => {
  expect(
    STATES.filter((readingState) => workKind({ readingState }) === null),
  ).toEqual(["RECEIVING", "READ"]);
  expect(workKind({})).toBe("unreadable");
});
