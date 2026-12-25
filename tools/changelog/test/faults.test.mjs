// Plants one fault in a copy of the tool. The named test must turn red, so a test that tests
// nothing is found. The faults run at the same time, each in its own copy.

import assert from "node:assert/strict";
import fs from "node:fs";
import { availableParallelism } from "node:os";
import path from "node:path";
import { describe, test } from "node:test";
import { GATE_FAULTS } from "./gate-faults.mjs";
import { makeKit, REPOSITORY, startNode } from "./kit.mjs";
import { RELEASE_FAULTS } from "./release-faults.mjs";

const FAULTS = {
  fragments: [
    ["an unknown key is refused", "!keys.includes(key)", "key === ''"],
    ["a repeated key is refused", "fields.has(key)", "false"],
    [
      "a headline of more than 100 bytes is refused",
      "size <= LINE_MAX_BYTES",
      "value.length <= LINE_MAX_BYTES",
    ],
    [
      "security without headline is refused",
      "!field?.value",
      "field?.value === ''",
    ],
    [
      "added without upgrade is refused",
      "if (USER_TYPES.includes(type)) fail",
      "if (type === 'fixed') fail",
    ],
    [
      "a wrong value of upgrade is refused",
      'values.includes("none") && values.length > 1',
      "false",
    ],
    [
      "an upgrade that is not none needs a body",
      'value !== "none"',
      'value === "config"',
    ],
    [
      "a reference has the full form",
      "refs.some((ref) => !ONE_REFERENCE.test(ref))",
      "refs.length === 0",
    ],
    [
      "a bare number is refused in head and body",
      "each(plain, BARE_NUMBER",
      "each('', BARE_NUMBER",
    ],
    [
      "a closing keyword before a reference is refused",
      "each(text, CLOSING_KEYWORD",
      "each('', CLOSING_KEYWORD",
    ],
    ["a closing keyword before a reference is refused", "[*_`[(<]*", ""],
    [
      "the working name is refused in head and body",
      'new RegExp(workingName, "gi")',
      'new RegExp(workingName, "g")',
    ],
    [
      "the working name is permitted inside a reference",
      "each(plain, name",
      "each(text, name",
    ],
    [
      "a control character is refused",
      "each(text, CONTROL",
      "each('', CONTROL",
    ],
    ["an empty file is refused", 'text.trim() === ""', "false"],
    ["a file that is not UTF-8 is refused", "fatal: true", "fatal: false"],
    [
      "a heading in the body is refused",
      "HEADING.test(line)",
      "/^#/.test(line)",
    ],
    ["a body without a list is refused", "first || ", ""],
    [
      "an internal fragment has a body and no headline",
      'type !== "internal"',
      "true",
    ],
    ["a none fragment holds one short reason", 'text.includes("\\n")', "false"],
    ["the name is a type and a slug", "\\\\.md$", ""],
  ],
  validate: [
    [
      "every wrong file is named in one run",
      "return { code: 1, lines }",
      "return { code: 1, lines: [lines[0]] }",
    ],
    [
      "private data is refused in head and body, and never printed",
      "fragments.filter((fragment) => fragment.bytes)",
      "[]",
    ],
    ["a sub-folder is refused", "!stat.isFile()", "false", "fragments.mjs"],
    ["a link is refused", "stat.isSymbolicLink()", "false", "fragments.mjs"],
    [
      "a variable of a Git hook does not change the scan",
      '!name.startsWith("GIT_")',
      "true",
      "programs.mjs",
    ],
    [
      "a scan that stops is not a clean scan",
      "result.status !== 1",
      "result.status === 0",
      "private-data.mjs",
    ],
    [
      "a scan that finds nothing is not a clean scan",
      "!findings.some((finding) => finding.file === PLANTED)",
      "false",
      "private-data.mjs",
    ],
    [
      "without the rules for private data nothing is called valid",
      "!fs.existsSync(script)",
      "false",
      "private-data.mjs",
    ],
  ],
  new: [
    ["a new file of each type is valid", "- ${text}", "${text}"],
    ["new does not change a file that exists", 'flag: "wx"', 'flag: "w"'],
    [
      "new never writes outside changelog.d",
      "problems.length > 0",
      "problems.length > 1",
    ],
    [
      "new does not follow a link in the place of changelog.d",
      "!fs.lstatSync(",
      "!fs.statSync(",
      "fragments.mjs",
    ],
    [
      "new refuses a wrong type and a wrong text",
      "problems.length > 0",
      "false",
    ],
  ],
  versions: [
    [
      "N grows with added, changed, deprecated and removed",
      ', "removed"]',
      "]",
    ],
    [
      "P grows with only fixed, security and internal",
      '["added", ',
      '["added", "security", ',
    ],
    ["N grows with an upgrade that is not none", 'value !== "none"', "false"],
    [
      "P grows without a fragment that says something",
      "fragments.some(",
      "!fragments.length || fragments.some(",
    ],
    ["the first version follows 0.0.0", "[0, 0, 0]", "[0, 1, 0]"],
    [
      "the newest version is the greatest number",
      ".sort(compareVersions)",
      ".sort()",
    ],
    ["a version has three numbers", "(0|[1-9][0-9]*)", "([0-9]+)"],
    [
      "next prints only the version",
      "code: 0, lines: [",
      'code: 0, lines: ["TEST", ',
    ],
    ["next works before the first release", "return [];", "throw 0;"],
    ["next refuses a wrong fragment", "lines.length > 0", "false"],
    [
      "next does not guess when it cannot read releases.json",
      "!versions.every(",
      "versions.every(",
    ],
  ],
  ...GATE_FAULTS,
  ...RELEASE_FAULTS,
};

// A fault that changes nothing, so nobody finds it.
const BROKEN = {
  new: [["a new file of each type is valid", "- ${text}", "- ${text}"]],
};

/** The titles of the red tests in a kit. Without a title it runs the whole suite. */
async function redTests(root, suite, title = ".") {
  const { out } = await startNode(root, [
    "--test",
    "--test-reporter=tap",
    `--test-name-pattern=${title}`,
    // It has a time limit, and here other tests run beside it.
    "--test-skip-pattern=the hook is fast for a good fragment",
    `changelog/test/${suite}.test.mjs`,
  ]);
  assert.match(out, /^# tests [1-9]/m, out);
  return [...out.matchAll(/^\s*not ok [0-9]+ - (.*)$/gm)].map(
    ([, name]) => name,
  );
}

function plant(suite, [title, right, wrong, file = `${suite}.mjs`]) {
  test(`${suite}: a planted fault is found by "${title}"`, async () => {
    const root = makeKit();
    const full = path.join(root, "tools", "changelog", file);
    const text = fs.readFileSync(full, "utf8");
    assert.ok(text.includes(right), "the place for the fault is gone");
    fs.writeFileSync(
      full,
      text.replace(right, () => wrong),
    );
    const red = await redTests(root, suite, `^${title}$`);
    assert.ok(red.includes(title), `red: ${red.join("; ") || "none"}`);
  });
}

const broken = process.env.BROKEN_FAULTS === "yes";
describe("planted faults", { concurrency: availableParallelism() }, () => {
  for (const [suite, faults] of Object.entries(broken ? BROKEN : FAULTS)) {
    test(`${suite}: the copy without a fault is green`, async () => {
      assert.deepEqual(await redTests(makeKit(), suite), []);
    });
    for (const fault of faults) plant(suite, fault);
  }
});

if (!broken) {
  test("a planted fault that nobody finds turns this test red", async () => {
    const args = ["--test", "--test-reporter=tap"];
    args.push("changelog/test/faults.test.mjs");
    const extra = { BROKEN_FAULTS: "yes" };
    const { code, out } = await startNode(REPOSITORY, args, extra);
    assert.equal(code, 1, out);
    assert.match(out, /^\s*ok [0-9]+ - new: the copy without a fault/m);
    assert.match(out, /^\s*not ok [0-9]+ - new: a planted fault is found/m);
  });
}
