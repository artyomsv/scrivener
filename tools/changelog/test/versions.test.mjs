// The version rules (part 11, section 8.5) and the command next.

import assert from "node:assert/strict";
import fs from "node:fs";
import path from "node:path";
import { test } from "node:test";
import { compareVersions, nextVersion, parseVersion } from "../versions.mjs";
import { makeKit, runTool } from "./kit.mjs";

const USED = ["0.2.3"];
const fragment = (type, ...upgrade) => ({
  type,
  upgrade: upgrade.length > 0 ? upgrade : ["none"],
});
const releases = (...versions) =>
  JSON.stringify({ releases: versions.map((version) => ({ version })) });

test("N grows with added, changed, deprecated and removed", () => {
  for (const type of ["added", "changed", "deprecated", "removed"]) {
    const list = [fragment("fixed"), fragment(type), fragment("none")];
    assert.equal(nextVersion(list, USED), "0.3.0", type);
  }
});

test("P grows with only fixed, security and internal", () => {
  for (const type of ["fixed", "security", "internal"]) {
    assert.equal(nextVersion([fragment(type)], USED), "0.2.4", type);
  }
  const all = [fragment("fixed"), fragment("security"), fragment("internal")];
  assert.equal(nextVersion(all, USED), "0.2.4");
});

test("N grows with an upgrade that is not none", () => {
  for (const value of ["config", "migration", "format"]) {
    for (const type of ["fixed", "security", "internal"]) {
      const list = [fragment("fixed"), fragment(type, value)];
      assert.equal(nextVersion(list, USED), "0.3.0", `${type}, ${value}`);
    }
  }
});

test("P grows without a fragment that says something", () => {
  assert.equal(nextVersion([], USED), "0.2.4");
  assert.equal(nextVersion([fragment("none")], USED), "0.2.4");
});

test("the first version follows 0.0.0", () => {
  assert.equal(nextVersion([fragment("added")], []), "0.1.0");
  assert.equal(nextVersion([fragment("fixed")], []), "0.0.1");
});

test("the newest version is the greatest number", () => {
  const used = ["0.9.0", "0.10.1", "0.2.30"];
  assert.equal(nextVersion([fragment("fixed")], used), "0.10.2");
  assert.equal(nextVersion([fragment("added")], ["0.9.0", "1.4.2"]), "1.5.0");
  assert.ok(compareVersions([1, 0, 0], [0, 9, 9]) > 0);
  assert.equal(compareVersions([1, 2, 3], [1, 2, 3]), 0);
});

test("a version has three numbers", () => {
  assert.deepEqual(parseVersion("0.12.3"), [0, 12, 3]);
  for (const text of ["1.2", "v1.2.3", "1.2.3.4", "1.02.3", "1.2.3-TEST", ""]) {
    assert.equal(parseVersion(text), null, text);
  }
});

const GOOD = "---\nheadline: TEST\nupgrade: none\n---\n";

/** What next prints with this text in releases.json. */
function next(fragments, text) {
  const root = makeKit(fragments);
  if (text !== undefined) {
    fs.writeFileSync(path.join(root, "releases.json"), text);
  }
  return runTool(root, ["next"]);
}

test("next prints only the version", () => {
  const removed = { "removed-TEST.md": GOOD, "fixed-TEST.md": GOOD };
  const fixed = { "fixed-TEST.md": GOOD };
  assert.deepEqual(next(removed, releases("0.2.3")), {
    code: 0,
    out: "0.3.0\n",
  });
  assert.deepEqual(next(fixed, releases("0.2.3")), { code: 0, out: "0.2.4\n" });
});

test("next works before the first release", () => {
  const fixed = { "fixed-TEST.md": GOOD };
  assert.deepEqual(next(fixed), { code: 0, out: "0.0.1\n" });
  assert.deepEqual(next(fixed, releases()), { code: 0, out: "0.0.1\n" });
});

test("next refuses a wrong fragment", () => {
  const { code, out } = next({ "fixed-TEST.md": "- TEST\n" });
  assert.equal(code, 1, out);
  assert.match(out, /fixed-TEST\.md: the key headline is missing/);
  assert.doesNotMatch(out, /0\.0\.1/);
});

test("next does not guess when it cannot read releases.json", () => {
  for (const text of ["", "[]", "{}", releases("0.2"), releases(null)]) {
    const { code, out } = next({}, text);
    assert.equal(code, 2, out);
    assert.match(out, /^releases\.json /);
  }
});
