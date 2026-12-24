// The command new as a person starts it.

import assert from "node:assert/strict";
import fs from "node:fs";
import path from "node:path";
import { test } from "node:test";
import { TYPES } from "../fragments.mjs";
import { makeKit, runTool } from "./kit.mjs";

const allFiles = (root) => fs.readdirSync(root, { recursive: true }).sort();

test("a new file of each type is valid", () => {
  const root = makeKit();
  for (const type of TYPES) {
    const { code, out } = runTool(root, ["new", type, "TEST-slug", "TEST"]);
    assert.equal(code, 0, out);
    assert.match(out, new RegExp(`^made changelog\\.d/${type}-TEST-slug\\.md`));
  }
  const { code, out } = runTool(root);
  assert.equal(code, 0, out);
  assert.match(out, new RegExp(`^${TYPES.length} fragments are valid$`, "m"));
});

test("new does not change a file that exists", () => {
  const root = makeKit({ "none-TEST.md": "TEST-old\n" });
  const { code, out } = runTool(root, ["new", "none", "TEST", "TEST"]);
  assert.equal(code, 1, out);
  assert.match(out, /none-TEST\.md: the file exists/);
  const file = path.join(root, "changelog.d", "none-TEST.md");
  assert.equal(fs.readFileSync(file, "utf8"), "TEST-old\n");
});

test("new never writes outside changelog.d", () => {
  const root = makeKit();
  const before = allFiles(root);
  for (const slug of ["/../../TEST", "TEST/../../TEST", "TEST\\..\\TEST", ""]) {
    const { code, out } = runTool(root, ["new", "none", slug, "TEST"]);
    assert.equal(code, 1, out);
    assert.match(out, /the name is not <type>-<slug>\.md/);
  }
  assert.deepEqual(allFiles(root), before);
});

test("new does not follow a link in the place of changelog.d", () => {
  const root = makeKit();
  const elsewhere = path.join(root, "TEST-elsewhere");
  fs.mkdirSync(elsewhere);
  fs.rmSync(path.join(root, "changelog.d"), { recursive: true });
  fs.symlinkSync(elsewhere, path.join(root, "changelog.d"), "dir");
  const { code, out } = runTool(root, ["new", "none", "TEST", "TEST"]);
  assert.equal(code, 2, out);
  assert.deepEqual(fs.readdirSync(elsewhere), []);
});

test("new refuses a wrong type and a wrong text", () => {
  const root = makeKit();
  const before = allFiles(root);
  const wrong = [
    ["TEST", "TEST", /the name is not/],
    ["added", "", /the key headline is missing/],
    ["fixed", "T".repeat(101), /101 bytes, the limit is 100/],
    ["internal", "", /a heading/],
    ["none", "TEST-NAME", /the working name/],
  ];
  for (const [type, text, reason] of wrong) {
    const { code, out } = runTool(root, ["new", type, "TEST", text]);
    assert.equal(code, 1, out);
    assert.match(out, reason);
  }
  assert.deepEqual(allFiles(root), before);
});
