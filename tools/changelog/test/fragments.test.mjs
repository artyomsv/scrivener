// Copied from artyomsv/code-spire, tools/changelog/test/validate.test.mjs,
// commit 22b0dfa77e39fe1c65f00084e720c78c9e7f0bab, and changed.
// Each refused case has its own test. faults.test.mjs needs the titles.

import assert from "node:assert/strict";
import { test } from "node:test";
import { fragmentName, parseFragment, USER_TYPES } from "../fragments.mjs";

const NAME = "TEST-NAME"; // stands for the working name of the product
const HEAD = "headline: TEST headline\nupgrade: none\n";

function parse(file, text) {
  return parseFragment(file, Buffer.from(text), NAME);
}
/** A fragment of the type "fixed" with these lines in the head. */
function fixed(head, body = "- TEST body.\n") {
  return parse("fixed-TEST.md", `---\n${head}---\n${body}`);
}
function accepted(fragment) {
  assert.deepEqual(fragment.problems, []);
  return fragment;
}
/** Exactly these problems, so a text is not refused for another reason. */
function refused(fragment, ...problems) {
  assert.equal(
    fragment.problems.length,
    problems.length,
    fragment.problems.join("\n"),
  );
  problems.forEach((problem, i) => assert.match(fragment.problems[i], problem));
}

test("a user fragment is read", () => {
  const fragment = accepted(
    fixed(
      "headline: TEST headline\nupgrade: config, migration\nrefs: owner/repo#0, owner/repo#1\n",
    ),
  );
  assert.equal(fragment.type, "fixed");
  assert.equal(fragment.slug, "TEST");
  assert.equal(fragment.headline, "TEST headline");
  assert.deepEqual(fragment.upgrade, ["config", "migration"]);
  assert.deepEqual(fragment.refs, ["owner/repo#0", "owner/repo#1"]);
  assert.equal(fragment.body, "- TEST body.");
});

test("Windows line ends are read", () => {
  const text = `---\n${HEAD}---\n- TEST body.\n`.replaceAll("\n", "\r\n");
  assert.equal(accepted(parse("fixed-TEST.md", text)).body, "- TEST body.");
});

test("a user fragment with upgrade: none needs no body", () => {
  assert.equal(accepted(fixed(HEAD, "")).body, "");
});

test("the name is a type and a slug", () => {
  assert.deepEqual(fragmentName("added-0.A_b-c.md"), {
    type: "added",
    slug: "0.A_b-c",
  });
  for (const name of [
    "feature-TEST.md",
    "added.md",
    "added-.md",
    "added--TEST.md",
    "added-TEST.txt",
    "added-TE ST.md",
    "Added-TEST.md",
    "TEST.txt",
  ]) {
    refused(parse(name, `---\n${HEAD}---\n`), /the name is not <type>-<slug>/);
  }
});

test("an empty file is refused", () => {
  refused(parse("fixed-TEST.md", ""), /the file is empty/);
  refused(parse("none-TEST.md", " \n\n"), /the file is empty/);
});

test("a file that is not UTF-8 is refused", () => {
  const bytes = Buffer.from([0x54, 0xff, 0x54]);
  refused(parseFragment("none-TEST.md", bytes, NAME), /not UTF-8/);
});

test("a control character is refused", () => {
  // With a NUL, Git and gitleaks do not read the file.
  refused(fixed(HEAD, "- TEST\u0000\n"), /line 5: a control character/);
  refused(fixed(HEAD, "- TEST\u2028TEST\n"), /line 5: a control character/);
  refused(
    fixed("headline: TEST\ttab\nupgrade: none\n"),
    /line 2: the headline holds a control character/,
  );
});

test("an unknown key is refused", () => {
  refused(fixed(`${HEAD}audience: TEST\n`), /line 4: an unknown key/);
  refused(fixed(`${HEAD}TEST\n`), /line 4: an unknown key/);
  refused(fixed(`${HEAD}Refs: owner/repo#0\n`), /line 4: an unknown key/);
});

test("a repeated key is refused", () => {
  refused(fixed(`${HEAD}upgrade: none\n`), /line 4: the key upgrade is there/);
});

test("a head without its end is refused", () => {
  refused(parse("fixed-TEST.md", `---\n${HEAD}`), /line 1: the head has no/);
});

for (const type of USER_TYPES) {
  test(`${type} without headline is refused`, () => {
    const text = "---\nupgrade: none\n---\n- TEST\n";
    refused(parse(`${type}-TEST.md`, text), /headline is missing/);
  });
  test(`${type} without upgrade is refused`, () => {
    const text = "---\nheadline: TEST\n---\n- TEST\n";
    refused(parse(`${type}-TEST.md`, text), /upgrade is missing/);
  });
}

test("a headline of more than 100 bytes is refused", () => {
  const head = (text) => fixed(`headline: ${text}\nupgrade: none\n`);
  accepted(head("x".repeat(100)));
  refused(head("x".repeat(101)), /line 2: the headline has 101 bytes/);
  // 51 letters of 2 bytes: bytes count, not letters.
  refused(head("ä".repeat(51)), /line 2: the headline has 102 bytes/);
});

test("a wrong value of upgrade is refused", () => {
  const head = (value) => fixed(`headline: TEST\nupgrade: ${value}\n`);
  accepted(head("config, migration, format"));
  refused(head("TEST"), /line 3: upgrade holds only/);
  refused(head(""), /line 3: upgrade holds only/);
  refused(head("config,"), /line 3: upgrade holds only/);
  refused(head("config, config"), /line 3: upgrade holds a value twice/);
  refused(head("none, config"), /line 3: upgrade: none stands alone/);
});

test("an upgrade that is not none needs a body", () => {
  for (const value of ["config", "migration", "format"]) {
    const head = `headline: TEST\nupgrade: ${value}\n`;
    accepted(fixed(head));
    refused(fixed(head, "\n"), /the body is missing/);
  }
});

test("a reference has the full form", () => {
  const refs = (value) => fixed(`${HEAD}refs: ${value}\n`);
  accepted(refs("owner/repo#0"));
  refused(refs("repo"), /line 4: refs holds only owner\/repo#N/);
  refused(refs(""), /line 4: refs holds only owner\/repo#N/);
  refused(refs("owner/repo#0 owner/repo#1"), /line 4: refs holds only/);
  refused(refs("#0"), /line 4: a bare number/, /line 4: refs holds only/);
  refused(refs("repo#0"), /line 4: a bare number/, /line 4: refs holds only/);
});

test("a bare number is refused in head and body", () => {
  refused(
    fixed("headline: TEST #0\nupgrade: none\n"),
    /line 2: a bare number, write owner\/repo#N/,
  );
  refused(fixed(HEAD, "- TEST\n- TEST (#0)\n"), /line 6: a bare number/);
  refused(fixed(HEAD, "- TEST repo#0\n"), /line 5: a bare number/);
  accepted(fixed(HEAD, "- TEST owner/repo#0, &#39; and #TEST\n"));
});

test("a closing keyword before a reference is refused", () => {
  const words = ["close", "closes", "closed", "fix", "fixes", "fixed"];
  words.push("resolve", "resolves", "resolved", "FIXES", "Closes:");
  for (const word of words) {
    refused(
      fixed(HEAD, `- TEST ${word} owner/repo#0\n`),
      /line 5: a closing keyword/,
    );
    refused(
      fixed(`headline: ${word} owner/repo#0\nupgrade: none\n`),
      /line 2: a closing keyword/,
    );
  }
  for (const target of ["GH-0", "https://example.invalid/issues/0"]) {
    refused(fixed(HEAD, `- fixes\n  ${target}\n`), /line 5: a closing keyword/);
  }
  for (const text of [
    "fixes:owner/repo#0",
    "fixes : owner/repo#0",
    "fixes [owner/repo#0](TEST)",
    "**fixes** owner/repo#0",
    "fixes `owner/repo#0`",
    "fixed (owner/repo#0)",
  ]) {
    refused(fixed(HEAD, `- ${text}\n`), /line 5: a closing keyword/);
  }
  accepted(fixed(HEAD, "- TEST is fixed. See owner/repo#0, a prefix\n"));
  accepted(
    fixed("headline: TEST is fixed\nrefs: owner/repo#0\nupgrade: none\n"),
  );
});

test("the working name is refused in head and body", () => {
  refused(fixed(HEAD, "- The test-name app\n"), /line 5: the working name/);
  refused(
    fixed("headline: TEST-NAMEs\nupgrade: none\n"),
    /line 2: the working name/,
  );
});

test("the working name is permitted inside a reference", () => {
  accepted(fixed(`${HEAD}refs: owner/test-name#0\n`));
});

test("a body without a list is refused", () => {
  refused(fixed(HEAD, "TEST\n"), /line 5: not a part of a list/);
  refused(fixed(HEAD, "- TEST\nTEST\n"), /line 6: not a part of a list/);
  refused(fixed(HEAD, "  TEST\n"), /line 5: not a part of a list/);
  accepted(fixed(HEAD, "\n- TEST\n  more\n\n  - TEST\n- TEST\n"));
});

test("a heading in the body is refused", () => {
  for (const heading of ["# TEST", "- ## TEST", "  ### TEST", "  <h2>TEST"]) {
    refused(fixed(HEAD, `- TEST\n${heading}\n`), /line 6: a heading/);
  }
  refused(fixed(HEAD, "- TEST\n  ===\n"), /line 6: a heading/);
  refused(fixed(HEAD, "- TEST\n  ---\n"), /line 6: a heading/);
});

test("an internal fragment has a body and no headline", () => {
  const plain = accepted(parse("internal-TEST.md", "- TEST\n"));
  assert.deepEqual(plain.upgrade, ["none"]);
  const text = "---\nupgrade: config\nrefs: owner/repo#0\n---\n";
  const full = accepted(parse("internal-TEST.md", `${text}- TEST\n`));
  assert.deepEqual(full.upgrade, ["config"]);
  refused(parse("internal-TEST.md", text), /an internal fragment needs a body/);
  refused(
    parse("internal-TEST.md", "---\nheadline: TEST\n---\n- TEST\n"),
    /line 2: an unknown key/,
  );
});

test("a none fragment holds one short reason", () => {
  assert.equal(
    accepted(parse("none-TEST.md", "TEST reason\n")).body,
    "TEST reason",
  );
  refused(parse("none-TEST.md", "TEST\nTEST\n"), /has one line/);
  refused(parse("none-TEST.md", "x".repeat(101)), /the reason has 101 bytes/);
  refused(
    parse("none-TEST.md", "---\nrefs: owner/repo#0\n---\nTEST"),
    /no head/,
  );
  refused(parse("none-TEST.md", "TEST #0"), /line 1: a bare number/);
});

test("all problems of one file are named", () => {
  refused(
    parse("changed-TEST.md", "---\nTEST: TEST\n---\nTEST #0\n"),
    /line 4: a bare number/,
    /line 2: an unknown key/,
    /headline is missing/,
    /upgrade is missing/,
    /line 4: not a part of a list/,
  );
});

test("a message never quotes the text of the file", () => {
  const { problems } = parse(
    "fixed-TEST.md",
    "---\nCANARY-key: CANARY-a\nheadline: CANARY-b #0\nupgrade: CANARY-c\nrefs: CANARY-d\n---\nCANARY-e\n",
  );
  assert.equal(problems.length, 5, problems.join("\n"));
  assert.doesNotMatch(problems.join("\n"), /CANARY/);
});
