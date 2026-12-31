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
    "stored_keys",
    "stored_sessions",
    "stored_files",
    "stored_sizes",
    "stored_log",
    "stored_deletions",
    "stored_requests",
    "stored_backups",
    "read_login",
    "read_times",
    "read_files",
    "read_sizes",
    "kept_account",
    "kept_events",
    "kept_files",
    "kept_backups",
    "kept_log",
    "kept_deletions",
    "kept_sessions",
    "kept_requests",
    "right_files",
    "right_rename",
    "right_delete_document",
  ]);
});

/** Each record of architecture.md 4.9 and the row of the page that names it. */
const ROW_OF: Record<string, string> = {
  User: "stored_account",
  Vault: "stored_account",
  "Unlock method": "stored_keys",
  "Old vault key, key change": "stored_keys",
  "Data key": "stored_sizes",
  "Vault session": "stored_sessions",
  "Unlock check": "stored_requests",
  "Stored object": "stored_sizes",
  Upload: "stored_files",
  "Page set": "stored_texts",
  Document: "stored_files",
  "Value set": "stored_texts",
  "Split plan": "stored_texts",
  "Search index": "stored_texts",
  Job: "stored_jobs",
  "Job attempt": "stored_jobs",
  "Job result": "stored_jobs",
  Consent: "stored_ai",
  "AI use": "stored_ai",
  "Agent run": "stored_questions",
  "Proposal, open question": "stored_questions",
  "Period (a year)": "stored_years",
  Return: "stored_years",
  "Frozen return": "stored_years",
  "Deletion task": "stored_deletions",
  "Idempotency key": "stored_requests",
  "Access log": "stored_log",
  "Login account (Keycloak)": "stored_login",
};

/** Records without a row, each with its reason. */
const NO_ROW: Record<string, string> = {
  "Mail queue (later)": "No table yet, and the app sends no mail",
  Installation: "Belongs to the installation and to no person",
  "File without a row": "A random name that leads to no person",
  "Runner state": "Belongs to a machine",
  Corpus: "Public sources, and the names of its editors are for the operator",
};

// T-ARC-11 compares the same list with the database. So a new table makes this test red until the page has
// its row, or this file has the reason why not.
it("each record of the list of readable data has its row on the page", () => {
  const section = read("docs/architecture.md")
    .split("## 4.9 ")[1]
    ?.split("\n## ")[0];
  const records = [
    ...(section ?? "").matchAll(/^\| (?!Record )([^|]+) \|/gm),
  ].map((match) => (match[1] ?? "").replace(/ \(one record .*\)$/, ""));
  expect(records.toSorted()).toEqual(
    [...Object.keys(ROW_OF), ...Object.keys(NO_ROW)].toSorted(),
  );
  const rows = STORED.map(({ id }) => id);
  expect(Object.values(ROW_OF).filter((id) => !rows.includes(id))).toEqual([]);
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
