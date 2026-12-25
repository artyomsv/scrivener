// @vitest-environment node
import { readFileSync } from "node:fs";
import path from "node:path";
import PO from "pofile";
import { describe, expect, it } from "vitest";
import { KEPT, READERS, RIGHTS, STORED } from "./content";

const ROOT = path.resolve(import.meta.dirname, "../../../..");

function read(file: string): string {
  return readFileSync(path.join(ROOT, file), "utf8");
}

function textsOf(language: string): Map<string, string> {
  const file = read(`ui/src/i18n/locales/${language}.po`);
  return new Map(
    PO.parse(file).items.map(({ msgid, msgstr }) => [msgid, msgstr.join("")]),
  );
}

const PROMISES = [
  "promise.copy",
  "promise.no_key",
  "promise.session",
  "promise.ai",
];

describe("the promises", () => {
  const section = read("docs/architecture.md")
    .split("## 4.2 ")[1]
    ?.split("\n## ")[0];

  it("are the true sentences of the architecture, all of them", () => {
    const sentences = [
      ...(section ?? "").matchAll(/^- \*\*True:\*\* "(.+)"$/gm),
    ].map((match) => match[1]);
    const texts = textsOf("en");
    expect(PROMISES.map((key) => texts.get(key))).toEqual(sentences);
  });

  it("name who can still read, in the words of the architecture", () => {
    const sentence = textsOf("en").get("privacy.reads_while") ?? "";
    expect(sentence).toMatch(/^The server and the AI provider read text/);
    expect(section).toContain(sentence);
  });

  it.each(["en", "de"])("are the texts of part 08 in %s", (language) => {
    const specification = read("docs/spec/08-user-interface.md");
    const texts = textsOf(language);
    for (const key of PROMISES) {
      const row = specification
        .split("\n")
        .find((line) => line.startsWith(`| \`${key}\` |`));
      expect(row).toContain(`| ${texts.get(key) ?? "TEST no text"} |`);
    }
  });
});

it("only these facts are true today", () => {
  // Who finishes a function changes its mark, the text version and this list.
  const facts = [...STORED, ...READERS, ...KEPT, ...RIGHTS];
  expect(
    facts.filter(({ state }) => state === "now").map(({ id }) => id),
  ).toEqual([
    "stored_login",
    "stored_password",
    "stored_events",
    "stored_account",
    "stored_cookie",
    "stored_browser",
    "read_login",
    "read_times",
    "kept_account",
    "kept_events",
  ]);
});

it("each fact has its texts", () => {
  const texts = textsOf("en");
  const keys = [
    ...[...STORED, ...READERS, ...KEPT, ...RIGHTS].map(({ id }) => id),
    ...STORED.map(({ id }) => `${id}_how`),
    ...KEPT.map(({ id }) => `${id}_time`),
  ];
  expect(keys.filter((key) => !texts.has(`privacy.${key}`))).toEqual([]);
});
