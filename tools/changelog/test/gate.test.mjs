// The command gate as CI starts it, in a repository with SHA-256.

import assert from "node:assert/strict";
import { test } from "node:test";
import { isCounted, NOT_COUNTED } from "../gate.mjs";
import { commit, makeRepository, runGit, runTool } from "./kit.mjs";

const CODE = "vault-service/src/main/java/TEST.java";
const ZEROS = "0".repeat(64);
const fragment = (upgrade = "none") =>
  `---\nheadline: TEST\nupgrade: ${upgrade}\n---\n- TEST\n`;

function gate(root, base, head, ...more) {
  return runTool(root, ["gate", "--base", base, "--head", head, ...more]);
}

/** The result for one commit with these files, after a commit with the files of "before". */
function gateOf(files, before = {}, ...more) {
  const { root, start } = makeRepository(before);
  return gate(root, start, commit(root, files), ...more);
}

function green({ code, out }) {
  assert.equal(code, 0, out);
}
function red({ code, out }, ...reasons) {
  assert.equal(code, 1, out);
  for (const reason of reasons) assert.match(out, reason);
}

test("each entry of the list has a file that does not count", () => {
  const files = [
    "docs/TEST.md",
    "design/TEST/TEST.css",
    "ci/TEST.sh",
    "tools/TEST.mjs",
    ".github/workflows/TEST.yml",
    "changelog.d/none-TEST.md",
    "releases.json",
    "CHANGELOG.md",
    "arch/build.gradle.kts",
    "e2e/TEST.ts",
    "stack-tests/TEST.java",
    "fake-ai/TEST.java",
    "testdata/TEST.pdf",
    "vault-service/src/test/java/TEST.java",
    "ui/src/TEST.test.tsx",
  ];
  // Exactly one entry fits to each file, so the test is red when an entry is missing.
  const used = files.map((file) => {
    const fits = NOT_COUNTED.filter((pattern) => pattern.test(file));
    assert.equal(fits.length, 1, file);
    return fits[0];
  });
  assert.deepEqual(new Set(used), new Set(NOT_COUNTED));
  assert.equal(used.length, NOT_COUNTED.length);
});

test("everything else counts", () => {
  const files = [
    CODE,
    "vault-service/README.md",
    "agent/src/main/resources/docs/TEST.md",
    "deploy/images.lock",
    "deploy/local/README.md",
    "gradle/libs.versions.toml",
    "vault-service/gradle.lockfile",
    "ui/package-lock.json",
    "ui/src/TEST.tsx",
    "ui/src/tools/TEST.ts",
    "docproc/requirements.lock",
    "docs-TEST/TEST.md",
    "TEST-new/TEST.txt",
    "build.gradle.kts",
  ];
  for (const file of files) assert.ok(isCounted(file), file);
});

test("product code needs a new fragment", () => {
  red(
    gateOf({ [CODE]: "TEST\n" }),
    /^ {2}- vault-service\/src\/main\/java\/TEST\.java$/m,
    /changelog\.mjs new <type> <slug> <text>/,
  );
  green(gateOf({ [CODE]: "TEST\n", "changelog.d/none-TEST.md": "TEST\n" }));
  green(gateOf({ [CODE]: "TEST\n", "changelog.d/added-TEST.md": fragment() }));
});

test("a Markdown file inside a module needs a fragment", () => {
  red(gateOf({ "vault-service/TEST.md": "TEST\n" }), /vault-service\/TEST\.md/);
});

test("a deleted and a moved file need a fragment", () => {
  red(gateOf({ [CODE]: null }, { [CODE]: "TEST\n" }), /TEST\.java/);
  const moved = { [CODE]: null, "docs/TEST.java": "TEST\n" };
  red(gateOf(moved, { [CODE]: "TEST\n" }), /TEST\.java/);
});

test("only documents need no fragment", () => {
  green(gateOf({ "docs/TEST.md": "TEST\n", "AGENTS.md": "TEST\n" }));
});

test("an old fragment is not a new one", () => {
  const old = { "changelog.d/added-TEST.md": fragment() };
  const changed = { "changelog.d/added-TEST.md": `${fragment()}- TEST\n` };
  red(gateOf({ [CODE]: "TEST\n", ...changed }, old), /there is none/);
  const renamed = {
    "changelog.d/added-TEST.md": null,
    "changelog.d/added-TEST-2.md": fragment(),
  };
  red(gateOf({ [CODE]: "TEST\n", ...renamed }, old), /there is none/);
});

test("another file in changelog.d is not a fragment", () => {
  for (const file of ["TEST.md", "TEST/none-TEST.md", "none-TEST.txt"]) {
    const files = { [CODE]: "TEST\n", [`changelog.d/${file}`]: "TEST\n" };
    red(gateOf(files), /there is none/);
  }
});

test("a new fragment must be valid", () => {
  const files = { [CODE]: "TEST\n", "changelog.d/added-TEST.md": "- TEST\n" };
  red(gateOf(files), /added-TEST\.md: the key headline is missing/);
});

test("later work on master does not count", () => {
  const { root, start } = makeRepository();
  const master = commit(root, { [CODE]: "TEST\n" });
  runGit(root, "checkout", "--quiet", "--detach", start);
  green(gate(root, master, commit(root, { "docs/TEST.md": "TEST\n" })));
  // A fragment of another pull request does not help.
  runGit(root, "checkout", "--quiet", "--detach", master);
  const other = commit(root, { "changelog.d/none-TEST.md": "TEST\n" });
  runGit(root, "checkout", "--quiet", "--detach", start);
  red(gate(root, other, commit(root, { "ui/TEST.ts": "TEST\n" })), /ui\/TEST/);
});

test("the files come from the commits and not from the folder", () => {
  const { root, start } = makeRepository();
  const head = commit(root, { [CODE]: "TEST\n" });
  commit(root, { "changelog.d/none-TEST.md": "TEST\n" });
  red(gate(root, start, head), /there is none/);
});

test("only zeros as the base check all files", () => {
  const { root, start } = makeRepository({ [CODE]: "TEST\n" });
  red(gate(root, ZEROS, start), /TEST\.java/);
  const head = commit(root, { "changelog.d/none-TEST.md": "TEST\n" });
  green(gate(root, ZEROS, head));
  green(gate(root, "0".repeat(40), head));
});

test("a wrong or missing commit is not a green gate", () => {
  const { root, start } = makeRepository();
  const missing = `${"0".repeat(63)}1`;
  const wrong = [
    [start.slice(0, 12), start],
    ["HEAD", start],
    [start, "HEAD"],
    [start, start.slice(0, 40)],
    [missing, start],
    [start, missing],
  ];
  for (const [base, head] of wrong) {
    const { code, out } = gate(root, base, head);
    assert.equal(code, 2, out);
    assert.match(out, /the check is not complete/);
  }
});

test("a long list is cut and a name cannot start a new line", () => {
  const files = { "ui/a\n::error::TEST": "TEST\n" };
  for (let i = 10; i < 22; i++) files[`ui/b${i}`] = "TEST\n";
  const result = gateOf(files);
  red(result, /^ {2}- ui\/a\?::error::TEST$/m, /^ {2}and 3 more$/m);
  assert.doesNotMatch(result.out, /^::/m);
});

test("Dependabot needs no fragment", () => {
  const files = { "ui/package-lock.json": "TEST\n" };
  green(gateOf(files, {}, "--author", "dependabot[bot]"));
  for (const author of ["dependabot", "TEST-dependabot[bot]", ""]) {
    red(gateOf(files, {}, "--author", author), /package-lock\.json/);
  }
});
