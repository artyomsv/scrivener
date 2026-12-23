// Plants one fault in a copy of the tool. The named test must turn red, so a test that tests
// nothing is found.

import assert from "node:assert/strict";
import fs from "node:fs";
import path from "node:path";
import { test } from "node:test";
import { makeKit, runNode } from "./kit.mjs";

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
    [
      "a closing keyword before a reference is refused",
      "[*_`[(<]*",
      "",
    ],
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
      "private-data.mjs",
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
};

/** The titles of the red tests in a kit. Without a title it runs the whole suite. */
function redTests(root, suite, title = ".") {
  const { out } = runNode(root, [
    "--test",
    "--test-reporter=tap",
    `--test-name-pattern=${title}`,
    `changelog/test/${suite}.test.mjs`,
  ]);
  assert.match(out, /^# tests [1-9]/m, out);
  return [...out.matchAll(/^\s*not ok [0-9]+ - (.*)$/gm)].map(
    ([, name]) => name,
  );
}

for (const [suite, faults] of Object.entries(FAULTS)) {
  test(`${suite}: the copy without a fault is green`, () => {
    assert.deepEqual(redTests(makeKit(), suite), []);
  });
  for (const [title, right, wrong, file = `${suite}.mjs`] of faults) {
    test(`${suite}: a planted fault is found by "${title}"`, () => {
      const root = makeKit();
      const full = path.join(root, "tools", "changelog", file);
      const text = fs.readFileSync(full, "utf8");
      assert.ok(text.includes(right), "the place for the fault is gone");
      fs.writeFileSync(
        full,
        text.replace(right, () => wrong),
      );
      const red = redTests(root, suite, `^${title}$`);
      assert.ok(red.includes(title), `red: ${red.join("; ") || "none"}`);
    });
  }
}
