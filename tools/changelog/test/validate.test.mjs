// The command validate as a person or CI starts it, with the real rules for private data.

import assert from "node:assert/strict";
import fs from "node:fs";
import path from "node:path";
import { test } from "node:test";
import { parseFragment, TYPES } from "../fragments.mjs";
import { makeKit, REPOSITORY, runTool } from "./kit.mjs";

const GOOD = "---\nheadline: TEST\nupgrade: none\n---\n- TEST\n";
// Made at run time, so this file holds no value that the scan finds.
const AHV = ["756", "0000", "0000", "00"].join(".");
const IBAN = ["CH00", "0000", "0000", "0000", "0000", "0"].join(" ");

test("good fragments are valid", () => {
  const { code, out } = runTool(
    makeKit({ "fixed-TEST.md": GOOD, "none-TEST.md": "TEST\n" }),
  );
  assert.equal(code, 0, out);
  assert.match(out, /^2 fragments are valid$/m);
});

test("a folder with only README.md is valid", () => {
  const { code, out } = runTool(makeKit());
  assert.equal(code, 0, out);
  assert.match(out, /^0 fragments are valid$/m);
});

test("every wrong file is named in one run", () => {
  const { code, out } = runTool(
    makeKit({
      "added-TEST.md": "- TEST\n",
      "fixed-TEST.md": GOOD,
      "removed-TEST.md": "",
      "security-TEST.md": GOOD.replace("- TEST", `- ${AHV}`),
      "TEST.txt": "TEST\n",
    }),
  );
  assert.equal(code, 1, out);
  assert.match(out, /^changelog\.d\/added-TEST\.md: /m);
  assert.match(out, /^changelog\.d\/removed-TEST\.md: the file is empty$/m);
  assert.match(out, /^changelog\.d\/security-TEST\.md: line 5: private data/m);
  assert.match(out, /^changelog\.d\/TEST\.txt: the name is not/m);
  assert.doesNotMatch(out, /fixed-TEST/);
});

test("private data is refused in head and body, and never printed", () => {
  const { code, out } = runTool(
    makeKit({
      "added-TEST.md": GOOD.replace("headline: TEST", `headline: ${AHV}`),
      "none-TEST.md": `${IBAN}\n`,
    }),
  );
  assert.equal(code, 1, out);
  assert.match(
    out,
    /^changelog\.d\/added-TEST\.md: line 2: private data, rule docvault-ahv-number$/m,
  );
  assert.match(
    out,
    /^changelog\.d\/none-TEST\.md: line 1: private data, rule docvault-swiss-iban$/m,
  );
  assert.ok(!out.includes(AHV) && !out.includes(IBAN));
});

test("a variable of a Git hook does not change the scan", () => {
  const root = makeKit({ "none-TEST.md": `${AHV}\n` });
  const elsewhere = path.join(root, "TEST-elsewhere");
  const { code, out } = runTool(root, ["validate"], {
    GIT_DIR: elsewhere,
    GIT_INDEX_FILE: path.join(elsewhere, "index"),
  });
  assert.equal(code, 1, out);
  assert.match(out, /none-TEST\.md: line 1: private data/);
  assert.ok(!fs.existsSync(elsewhere));
});

test("a sub-folder is refused", () => {
  const root = makeKit();
  fs.mkdirSync(path.join(root, "changelog.d", "added-TEST.md"));
  const { code, out } = runTool(root);
  assert.equal(code, 1, out);
  assert.match(out, /added-TEST\.md: a sub-folder is not permitted/);
});

test("a link is refused", () => {
  const root = makeKit({ "fixed-TEST.md": GOOD });
  const folder = path.join(root, "changelog.d");
  fs.symlinkSync("fixed-TEST.md", path.join(folder, "added-TEST.md"));
  fs.rmSync(path.join(folder, "README.md"));
  fs.symlinkSync("fixed-TEST.md", path.join(folder, "README.md"));
  const { code, out } = runTool(root);
  assert.equal(code, 1, out);
  assert.match(out, /added-TEST\.md: a link is not permitted/);
  assert.match(out, /README\.md: a link is not permitted/);
});

/** Puts another program in the place of ci/secret-scan.sh. */
function withScan(text) {
  const root = makeKit({ "added-TEST.md": "- TEST\n", "none-TEST.md": "TEST" });
  fs.writeFileSync(path.join(root, "ci", "secret-scan.sh"), text);
  return root;
}
function notComplete({ code, out }, reason) {
  assert.equal(code, 2, out);
  assert.match(out, reason);
  assert.match(out, /the check is not complete/);
}

test("without the rules for private data nothing is called valid", () => {
  const root = withScan("");
  fs.rmSync(path.join(root, "ci", "secret-scan.sh"));
  const result = runTool(root);
  notComplete(result, /ci\/secret-scan\.sh is missing/);
  assert.match(result.out, /added-TEST\.md: the key headline is missing/);
});

test("a scan that stops is not a clean scan", () => {
  notComplete(runTool(withScan("exit 2\n")), /ended with 2 and not with 1/);
});

test("a scan that finds nothing is not a clean scan", () => {
  notComplete(runTool(withScan("exit 0\n")), /ended with 0 and not with 1/);
  notComplete(runTool(withScan("exit 1\n")), /did not find the planted value/);
});

test("without the working name or the folder the check stops", () => {
  const nameless = makeKit();
  fs.writeFileSync(path.join(nameless, "README.md"), "# TEST\n");
  notComplete(runTool(nameless), /README\.md does not say the working name/);
  const empty = makeKit();
  fs.rmSync(path.join(empty, "changelog.d"), { recursive: true });
  notComplete(runTool(empty), /changelog\.d is not a folder/);
});

test("a wrong command is a usage error", () => {
  const wrong = [
    [],
    ["TEST"],
    ["validate", "TEST"],
    ["validate", "--staged", "TEST"],
    ["next", "TEST"],
    ["new", "none", "TEST"],
    ["gate", "--base", "TEST"],
    ["gate", "--base", "TEST", "--head", "TEST", "--skip"],
    ["release"],
    ["release", "0.0.1", "TEST"],
    ["release", "0.0.1", "--way-back", "restore"],
    ["release", "0.0.1", "--reason", "TEST"],
    ["check-release"],
    ["check-release", "0.0.1", "TEST"],
    ["section"],
    ["section", "0.0.1", "TEST"],
  ];
  for (const args of wrong) {
    const { code, out } = runTool(makeKit(), args);
    assert.equal(code, 2, out);
    assert.match(out, /^usage: /);
  }
});

test("README.md has one valid sample per type", () => {
  const text = fs.readFileSync(
    path.join(REPOSITORY, "changelog.d", "README.md"),
    "utf8",
  );
  const samples = [...text.matchAll(/^```markdown (\S+)\n(.*?)^```$/gms)].map(
    ([, file, body]) => parseFragment(file, Buffer.from(body), "TEST-NAME"),
  );
  assert.deepEqual(
    samples.flatMap(({ file, problems }) => problems.map((p) => [file, p])),
    [],
  );
  assert.deepEqual(
    samples.map((sample) => sample.type).sort(),
    [...TYPES].sort(),
  );
});
