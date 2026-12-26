#!/usr/bin/env node
// Looks for vault codes and recovery keys in the log of a red browser test (part 11, section 7.8). No
// file holds such a code, so only its form is known: 9 groups of 4 characters. The first 8 are the whole
// secret.
//
//   node ci/code-in-log.mjs <log>
//
// It never prints a code: for each find the name of the test, the length and the line with the find
// replaced. Exit code 0: nothing found. 1: a find. 2: the search did not run.

import fs from "node:fs";
import { fileURLToPath } from "node:url";

const ESC = String.fromCharCode(27);
const BELL = String.fromCharCode(7);
// Colours, other signs for a terminal and links, also in the form that JSON gives them.
const MARKS = new RegExp(
  `(?:${ESC}|\\\\u001b|\\\\x1b)(?:\\[[0-9;?]*[@-~]|\\][^${BELL}${ESC}]*(?:${BELL}|${ESC}\\\\))`,
  "gi",
);
const SIGN = "[0-9A-HJKMNP-TV-Z]";
// What can stand between two characters of a code: a line break, a border of a table, "&#45;".
const BETWEEN = "(?:&#?[0-9A-Za-z]{2,8};|\\\\[nrt]|[^0-9A-Za-z&])*";
const WHOLE = `${SIGN}(?:${BETWEEN}${SIGN}){35}`;
// A cut code: 3 groups are 60 of its 160 bits.
const PIECE = `${SIGN}{4}(?:-${SIGN}{4}){2,}`;
// The sheet of a recovery key has other words before the last group. The same sign stands between all groups,
// else an ID beside a word looks like a sheet. The row of all characters and a long number are no code.
const SHEET = `(?<![0-9A-Za-z-])(?!0123456789ABCDEFGHJKMNPQRSTVWXYZ)(?!(?:[\\s-]*\\d){32})${SIGN}{4}(?<between>-|\\s+|)${SIGN}{4}(?:\\k<between>${SIGN}{4}){6,}`;
const FORMS = new RegExp(`${WHOLE}|${SHEET}|${PIECE}`, "g");
const TITLE = /^\s*\d+\) .*› (.+?)\s*─*$/;

// The rest of the line can hold a piece that is too short for a find. A code has no small letter, so
// only a capital letter before one is of another word.
const REST = /\(HERE\)|[0-9A-Z](?![a-z])/g;

/** Each find as {test, length, line}. The line holds "(HERE)" in the place of the find. */
export function findCodes(log) {
  const text = log.replaceAll(MARKS, "");
  const finds = [];
  for (const { 0: found, index } of text.matchAll(FORMS)) {
    // A random code without one letter does not happen. A row of numbers does.
    if (!/[A-Z]/.test(found)) continue;
    const before = text.slice(0, index);
    const titles = before.split("\n").map((line) => TITLE.exec(line)?.[1]);
    const end = text.indexOf("\n", index + found.length);
    const line =
      before.slice(before.lastIndexOf("\n") + 1) +
      "(HERE)" +
      text.slice(index + found.length, end < 0 ? text.length : end);
    finds.push({
      test: titles.findLast((title) => title !== undefined) ?? "no test",
      length: found.length,
      line: line
        .replaceAll(FORMS, "(HERE)")
        .replaceAll(REST, (sign) => (sign === "(HERE)" ? sign : "*"))
        .slice(0, 200),
    });
  }
  return finds;
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  let log;
  try {
    log = fs.readFileSync(process.argv[2], "utf8");
  } catch {
    console.error("usage: code-in-log.mjs <log>");
    process.exit(2);
  }
  const finds = findCodes(log);
  for (const { test, length, line } of finds) {
    console.log(`FOUND in "${test}", ${length} characters: ${line}`);
  }
  process.exitCode = finds.length > 0 ? 1 : 0;
}
