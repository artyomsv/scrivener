// ci/hooks/pre-commit and changelog fragments, with real commits.

import assert from "node:assert/strict";
import fs from "node:fs";
import path from "node:path";
import { test } from "node:test";
import { makeRepository, runGit, tryGit } from "./kit.mjs";

const GOOD = "---\nheadline: TEST\nupgrade: none\n---\n";
const WRONG = "- TEST\n";
const FILE = "changelog.d/added-TEST.md";
const LIMIT_MS = 2000; // the target of E34-07

function repository(files = {}) {
  const { root } = makeRepository(files);
  runGit(root, "config", "core.hooksPath", "ci/hooks");
  return root;
}
function write(root, file, text) {
  fs.mkdirSync(path.dirname(path.join(root, file)), { recursive: true });
  fs.writeFileSync(path.join(root, file), text);
}
const tryCommit = (root, ...more) =>
  tryGit(root, "commit", "--message=TEST", ...more);

function made({ code, out }) {
  assert.equal(code, 0, out);
}
function stopped({ code, out }, reason) {
  assert.equal(code, 1, out);
  assert.match(out, reason);
  assert.match(out, /pre-commit: the commit is stopped/);
}

test("the hook stops a wrong fragment", () => {
  const root = repository();
  write(root, FILE, WRONG);
  runGit(root, "add", FILE);
  stopped(tryCommit(root), /added-TEST\.md: the key headline is missing/);
  write(root, FILE, GOOD);
  runGit(root, "add", FILE);
  made(tryCommit(root));
});

test("the hook reads the staged file and not the one in the folder", () => {
  const root = repository();
  write(root, FILE, WRONG);
  runGit(root, "add", FILE);
  write(root, FILE, GOOD);
  stopped(tryCommit(root), /added-TEST\.md: the key headline is missing/);
  runGit(root, "add", FILE);
  write(root, FILE, WRONG);
  write(root, "changelog.d/added-TEST-2.md", WRONG);
  made(tryCommit(root));
});

test("the hook reads the index of commit --all", () => {
  const root = repository({ [FILE]: GOOD });
  write(root, FILE, WRONG);
  stopped(tryCommit(root, "--all"), /the key headline is missing/);
});

test("the hook refuses a link and a sub-folder", () => {
  const root = repository();
  fs.symlinkSync("README.md", path.join(root, FILE));
  runGit(root, "add", FILE);
  stopped(tryCommit(root), /added-TEST\.md: only files, no link/);
  runGit(root, "rm", "--quiet", "--cached", FILE);
  write(root, "changelog.d/TEST/none-TEST.md", "TEST\n");
  runGit(root, "add", "changelog.d/TEST");
  stopped(tryCommit(root), /TEST\/none-TEST\.md: only files, no link/);
});

test("the hook does not look at fragments when none changed", () => {
  const root = repository({ [FILE]: WRONG });
  write(root, "docs/TEST.md", "TEST\n");
  runGit(root, "add", "docs");
  made(tryCommit(root));
});

test("the hook finds private data in a fragment", () => {
  const root = repository();
  const value = ["756", "0000", "0000", "00"].join(".");
  write(root, FILE, `${GOOD}- ${value}\n`);
  runGit(root, "add", FILE);
  const result = tryCommit(root);
  stopped(result, /FOUND docvault-ahv-number/);
  assert.ok(!result.out.includes(value));
});

test("the hook is fast for a good fragment", (context) => {
  const root = repository();
  // The best of three: the first one can load gitleaks, and the computer can be busy.
  const times = [1, 2, 3].map((number) => {
    write(root, `changelog.d/added-TEST-${number}.md`, GOOD);
    runGit(root, "add", "changelog.d");
    const start = performance.now();
    made(tryCommit(root));
    return Math.round(performance.now() - start);
  });
  context.diagnostic(`a commit with the hook took ${times.join(", ")} ms`);
  assert.ok(Math.min(...times) < LIMIT_MS, `${times}`);
});
