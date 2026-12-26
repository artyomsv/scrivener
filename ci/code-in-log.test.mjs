import assert from "node:assert/strict";
import { test } from "node:test";
import { findCodes } from "./code-in-log.mjs";

// V12 of part 01, section 21.2. Its secret counts from 0.
const CODE = "000G-40R4-0M30-E209-185G-R38E-1W81-24GK-FVAM";
const ESC = String.fromCharCode(27);
const cut = (text) => `${CODE.slice(0, 22)}${text}${CODE.slice(22)}`;

test("a find has its test, its length and its place, and not the code", () => {
  const log = `  1) [chromium] › a.spec.ts:3:1 › TEST old ───\n\n  2) [chromium] › a.spec.ts:4:1 › TEST red ───\n\n    Received: "${CODE}" and ${CODE}\n`;
  const [first, ...others] = findCodes(log);
  assert.deepEqual(first, {
    test: "TEST red",
    length: 44,
    line: '    Received: "(HERE)" and (HERE)',
  });
  assert.equal(others.length, 1);
  assert.ok(!JSON.stringify([first, others]).includes(CODE.slice(0, 9)));
});

test("the line shows no piece of a code that is too short for a find", () => {
  const [{ line }] = findCodes(
    `Expected: "${CODE.slice(0, 19)}??${CODE.slice(21, 25)} R4"`,
  );
  assert.equal(line, 'Expected: "(HERE)??***- **"');
});

test("each way to stand in a log", () => {
  const ways = {
    "no hyphen": CODE.replaceAll("-", ""),
    colour: cut(`${ESC}[7m`),
    "colour in JSON": cut("\\u001b[27m"),
    "line break": cut("\n      "),
    "line break in JSON": cut("\\n"),
    "border of a table": cut(" │\n│ "),
    "HTML entity": CODE.replaceAll("-", "&#45;"),
    "cut at the end": `${CODE.slice(0, 14)}…`,
    "cut at the start": `...${CODE.slice(-14)}`,
  };
  for (const [name, text] of Object.entries(ways)) {
    assert.equal(findCodes(`TEST "${text}"`).length, 1, name);
  }
});

// The page writes the groups of a sheet without a sign between them.
test("the sheets of a vault code and of a recovery key", () => {
  const key = CODE.replace("FVAM", "PKBN");
  const groups = key.slice(0, -5);
  const plain = groups.replaceAll("-", "");
  const sheets = {
    "vault code": `vault code: ${CODE.replaceAll("-", "")}`,
    "recovery key": `paragraph: ${plain}\n- paragraph: "Check group: PKBN"`,
    "German recovery key": `${plain}Prüfgruppe: PKBN`,
    "with spaces": `${groups.replaceAll("-", " ")} Check group: PKBN`,
    "in two lines": `${groups.replaceAll("-", " ").replace("E209 ", "E209\n  ")} Check group: PKBN`,
    "in two lines of JSON": `${groups.replaceAll("-", " ").replace("E209 ", "E209\\n")} Check group: PKBN`,
    "with line breaks": `${groups.replaceAll("-", "\n")}\nCheck group: PKBN`,
  };
  for (const [name, text] of Object.entries(sheets)) {
    const finds = findCodes(`TEST ${text}`);
    assert.equal(finds.length, 1, name);
    assert.ok(!finds[0].line.includes("PKBN"), name);
  }
});

test("a code beside an ID", () => {
  const id = "00000000-0000-4000-8000-000000000001";
  for (const code of [CODE, CODE.replaceAll("-", "")]) {
    assert.equal(findCodes(`${id} ${code}`).length, 1);
    assert.equal(findCodes(`${code} ${id}`).length, 1);
  }
});

test("other text is no code", () => {
  const texts = [
    "TEST-A11-03 TEST-nobody",
    "00000000-0000-4000-8000-000000000001",
    "TEST 00000000-0000-4000-8000-000000000001 TEST",
    "0123456789ABCDEFGHJKMNPQRSTVWXYZ",
    "0123456789".repeat(9),
    "a".repeat(64),
    "(a vault code)",
    "",
  ];
  for (const text of texts) assert.deepEqual(findCodes(text), [], text);
});
