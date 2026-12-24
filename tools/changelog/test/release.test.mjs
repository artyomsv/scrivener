// The commands release, check-release and section as a person or CI starts them, in a repository
// with SHA-256.

import assert from "node:assert/strict";
import fs from "node:fs";
import path from "node:path";
import { test } from "node:test";
import { commit, makeRepository, runGit, runTool } from "./kit.mjs";

// Made at run time, so this file holds no value that the scan finds.
const AHV = ["756", "0000", "0000", "00"].join(".");
const user = (headline, upgrade = "none", refs = "", body = "- TEST\n") =>
  `---\nheadline: ${headline}\nupgrade: ${upgrade}\n${refs && `refs: ${refs}\n`}---\n${body}`;
const FIXED = { "changelog.d/fixed-TEST.md": user("TEST-fixed") };
// One fragment of each kind that the form of the two files knows.
const MANY = {
  "changelog.d/added-TEST.md": user("TEST-added", "none", "owner/repo#0"),
  "changelog.d/added-TEST-2.md": user("TEST-short", "none", "", ""),
  "changelog.d/fixed-TEST.md": user(
    "TEST-fixed",
    "format, config",
    "owner/repo#0, owner/repo#1",
    "- TEST-one\n  TEST-two\n\n- TEST-three\n",
  ),
  "changelog.d/internal-TEST.md":
    "---\nupgrade: migration\nrefs: owner/repo#2\n---\n- TEST-inside\n",
  "changelog.d/none-TEST.md": "TEST-nothing\n",
};

const read = (root, file) => fs.readFileSync(path.join(root, file), "utf8");
const readReleases = (root) => JSON.parse(read(root, "releases.json")).releases;
const today = () => new Date().toISOString().slice(0, 10);

function green({ code, out }) {
  assert.equal(code, 0, out);
  return out;
}
function red({ code, out }, ...reasons) {
  assert.equal(code, 1, out);
  for (const reason of reasons) assert.match(out, reason);
  return out;
}

/** A repository with these fragments, and with a commit of this release if there is a version. */
function repository(files, version) {
  const { root } = makeRepository(files);
  if (version) {
    green(runTool(root, ["release", version]));
    commit(root, {});
  }
  return root;
}
function isUnchanged(root) {
  assert.equal(runGit(root, "status", "--porcelain"), "");
}

test("the whole way of two releases", () => {
  const root = repository({});
  green(runTool(root, ["new", "added", "TEST", "TEST-first"]));
  green(runTool(root));
  assert.equal(green(runTool(root, ["next"])), "0.1.0\n");
  green(runTool(root, ["release", "0.1.0"]));
  assert.deepEqual(fs.readdirSync(path.join(root, "changelog.d")), [
    "README.md",
  ]);
  green(runTool(root, ["check-release", "0.1.0"]));
  assert.match(green(runTool(root, ["section", "0.1.0"])), /TEST-first/);
  assert.match(commit(root, {}), /^[0-9a-f]{64}$/);

  green(runTool(root, ["new", "fixed", "TEST", "TEST-second"]));
  assert.equal(green(runTool(root, ["next"])), "0.1.1\n");
  green(runTool(root, ["release", "0.1.1"]));
  green(runTool(root, ["check-release", "0.1.1"]));
  const versions = readReleases(root).map((release) => release.version);
  assert.deepEqual(versions, ["0.1.1", "0.1.0"]);
  const headings = read(root, "CHANGELOG.md").match(/^## .*$/gm);
  assert.deepEqual(headings, [
    `## 0.1.1 - ${today()}`,
    `## 0.1.0 - ${today()}`,
  ]);
  const older = green(runTool(root, ["section", "0.1.0"]));
  assert.match(older, /TEST-first/);
  assert.doesNotMatch(older, /TEST-second|0\.1/);
});

test("releases.json has the form of the specification", () => {
  const root = repository(MANY, "0.1.0");
  assert.deepEqual(readReleases(root), [
    {
      version: "0.1.0",
      date: today(),
      upgrade: ["config", "migration", "format"],
      entries: [
        { type: "added", headline: "TEST-short", refs: [] },
        { type: "added", headline: "TEST-added", refs: ["owner/repo#0"] },
        {
          type: "fixed",
          headline: "TEST-fixed",
          refs: ["owner/repo#0", "owner/repo#1"],
        },
      ],
    },
  ]);
});

test("CHANGELOG.md has one section per version", () => {
  const root = repository(MANY, "0.1.0");
  const text = read(root, "CHANGELOG.md");
  assert.equal(
    text.slice(text.indexOf("## ")),
    `## 0.1.0 - ${today()}

Upgrade: config, migration, format

### Added

- **TEST-short**
- **TEST-added** (owner/repo#0)
  - TEST

### Fixed

- **TEST-fixed** (owner/repo#0, owner/repo#1)
  - TEST-one
    TEST-two

  - TEST-three

### Internal

- TEST-inside
  Refs: owner/repo#2
`,
  );
  assert.match(text, /^# Changelog\n\nWritten by /);
  green(runTool(root, ["check-release", "0.1.0"]));
});

test("a release without a fragment is possible", () => {
  const root = repository({}, "0.0.1");
  assert.deepEqual(readReleases(root)[0].upgrade, ["none"]);
  green(runTool(root, ["check-release", "0.0.1"]));
  assert.equal(green(runTool(root, ["section", "0.0.1"])), "Upgrade: none\n");
});

test("a wrong fragment leaves all files unchanged", () => {
  const wrong = { "changelog.d/added-TEST.md": "- TEST\n" };
  const root = repository({ ...FIXED, ...wrong });
  red(runTool(root, ["release", "0.1.0"]), /added-TEST\.md: the key headline/);
  isUnchanged(root);
});

test("a fragment with private data leaves all files unchanged", () => {
  const root = repository({ "changelog.d/none-TEST.md": `${AHV}\n` });
  const out = red(runTool(root, ["release", "0.0.1"]), /line 1: private data/);
  assert.ok(!out.includes(AHV));
  isUnchanged(root);
});

test("a used version is refused", () => {
  const root = repository(FIXED, "0.0.1");
  red(runTool(root, ["release", "0.0.1"]), /the version 0\.0\.1 is used/);
  isUnchanged(root);
});

test("a step that is too small is refused, a larger one is not", () => {
  const root = repository(MANY);
  for (const version of ["0.0.1", "0.0.9"]) {
    const result = runTool(root, ["release", version]);
    red(result, /is too small, the smallest one is 0\.1\.0/);
  }
  for (const version of ["v0.1.0", "0.1", "0.01.0"]) {
    const result = runTool(root, ["release", version]);
    red(result, /does not have the form X\.Y\.Z/);
  }
  isUnchanged(root);
  green(runTool(root, ["release", "0.3.0"]));
  commit(root, FIXED);
  red(runTool(root, ["release", "0.2.9"]), /the smallest one is 0\.3\.1/);
});

test("a person may choose a stricter way back", () => {
  for (const wayBack of ["restore", "forward-only"]) {
    const root = repository(FIXED);
    const choice = ["--way-back", wayBack, "--reason", " TEST-reason "];
    green(runTool(root, ["release", "0.0.1", ...choice]));
    const [release] = readReleases(root);
    assert.equal(release.wayBack, wayBack);
    assert.equal(release.wayBackReason, "TEST-reason");
    green(runTool(root, ["check-release", "0.0.1"]));
    const text = green(runTool(root, ["section", "0.0.1"]));
    assert.match(
      text,
      new RegExp(`^Way back: ${wayBack}\\. TEST-reason$`, "m"),
    );
  }
});

test("a weaker class is refused", () => {
  const root = repository(FIXED);
  for (const wayBack of ["previous-images", "TEST", ""]) {
    const choice = ["--way-back", wayBack, "--reason", "TEST"];
    red(
      runTool(root, ["release", "0.0.1", ...choice]),
      /only a stricter class/,
    );
  }
  isUnchanged(root);
});

test("the reason has the rules of a fragment", () => {
  const root = repository(FIXED);
  const wrong = [
    ["", /--reason: the file is empty/],
    ["TEST\nTEST", /--reason: .* one line/],
    ["T".repeat(101), /--reason: .* 101 bytes/],
    ["TEST #0", /--reason: .* a bare number/],
    [AHV, /--reason: .* private data/],
  ];
  for (const [reason, message] of wrong) {
    const choice = ["--way-back", "restore", "--reason", reason];
    red(runTool(root, ["release", "0.0.1", ...choice]), message);
  }
  isUnchanged(root);
});

test("a late fragment is named and is in the section", () => {
  const root = repository(FIXED, "0.0.1");
  commit(root, {
    "changelog.d/internal-late.md": "- TEST-late-inside\n",
    "changelog.d/none-late.md": "TEST-late-nothing\n",
    "changelog.d/security-late.md": user("TEST-late", "config"),
  });
  const checked = green(runTool(root, ["check-release", "0.0.1"]));
  assert.match(checked, /^changelog\.d\/internal-late\.md: too late/m);
  assert.match(checked, /^changelog\.d\/none-late\.md: too late/m);
  assert.match(checked, /security-late\.md: too late .*upgrade: config$/m);
  const text = green(runTool(root, ["section", "0.0.1"]));
  const [before, late] = text.split("### Also in this release\n");
  assert.match(before, /TEST-fixed/);
  assert.match(late, /^Upgrade: config$/m);
  assert.match(late, /^- TEST-late-inside\n- \*\*TEST-late\*\*\n {2}- TEST$/m);
  assert.doesNotMatch(text, /TEST-late-nothing/);
  // The next release lists it.
  green(runTool(root, ["release", "0.1.0"]));
  assert.match(green(runTool(root, ["section", "0.1.0"])), /TEST-late/);
  // A fragment is only late for the newest version.
  commit(root, { "changelog.d/fixed-later.md": user("TEST-later") });
  assert.doesNotMatch(green(runTool(root, ["section", "0.0.1"])), /TEST-late/);
});

test("only a none fragment that is late adds nothing to the section", () => {
  const root = repository(FIXED, "0.0.1");
  const before = green(runTool(root, ["section", "0.0.1"]));
  assert.doesNotMatch(before, /Also in this release/);
  commit(root, { "changelog.d/none-late.md": "TEST\n" });
  assert.equal(green(runTool(root, ["section", "0.0.1"])), before);
});

test("a wrong late fragment is refused", () => {
  const root = repository(FIXED, "0.0.1");
  commit(root, { "changelog.d/added-late.md": "- TEST\n" });
  red(runTool(root, ["check-release", "0.0.1"]), /added-late\.md: the key/);
  red(runTool(root, ["section", "0.0.1"]), /added-late\.md: the key/);
});

test("check-release refuses another version", () => {
  const root = repository(FIXED, "0.0.1");
  commit(root, FIXED);
  green(runTool(root, ["release", "0.0.2"]));
  for (const version of ["0.0.1", "0.0.3", "TEST"]) {
    red(runTool(root, ["check-release", version]), /is another one/);
  }
  red(runTool(repository({}), ["check-release", "0.0.1"]), /is another one/);
  red(runTool(root, ["section", "0.0.3"]), /has no such version/);
});

/** Changes one text in one file after a good release. */
function changed(file, from, to) {
  const root = repository(MANY, "0.1.0");
  const text = read(root, file);
  assert.ok(text.includes(from), from);
  commit(root, { [file]: text.replace(from, to) });
  return root;
}

test("two files that name other versions are refused", () => {
  const wrong = [
    changed("CHANGELOG.md", "## 0.1.0", "## 0.1.1"),
    changed("CHANGELOG.md", ` - ${today()}`, " - 1970-01-01"),
    changed("CHANGELOG.md", "## 0.1.0", "## 0.2.0 - 1970-01-01\n\n## 0.1.0"),
  ];
  for (const root of wrong) {
    red(
      runTool(root, ["check-release", "0.1.0"]),
      /the same versions and dates/,
    );
    red(runTool(root, ["release", "0.4.0"]), /the same versions and dates/);
    isUnchanged(root);
  }
});

test("two files that say something else are refused", () => {
  const wrong = [
    changed("CHANGELOG.md", "TEST-added", "TEST-other"),
    changed("CHANGELOG.md", "### Added", "### Changed"),
    changed("CHANGELOG.md", "Upgrade: config", "Upgrade: none"),
    changed("CHANGELOG.md", "### Internal", "- **TEST**\n\n### Internal"),
    changed("releases.json", '"owner/repo#0"', '"owner/repo#9"'),
    changed("releases.json", '"type": "fixed"', '"type": "security"'),
  ];
  for (const root of wrong) {
    red(runTool(root, ["check-release", "0.1.0"]), /do not say the same/);
  }
});

test("a file that cannot be read is not a green check", () => {
  const root = repository(FIXED, "0.0.1");
  const [release] = readReleases(root);
  for (const part of ["date", "upgrade", "entries"]) {
    const releases = [{ ...release, [part]: undefined }];
    commit(root, { "releases.json": JSON.stringify({ releases }) });
    for (const command of ["check-release", "section", "release"]) {
      const { code, out } = runTool(root, [command, "0.0.1"]);
      assert.equal(code, 2, out);
      assert.match(out, /releases\.json does not have the form/);
    }
  }
});
