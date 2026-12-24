// The format of a changelog fragment (part 11, sections 8.1 and 8.2). It lives only here, so the
// check of a pull request and the release can never disagree.
//
// Copied from artyomsv/code-spire, tools/changelog/changelog.mjs,
// commit 22b0dfa77e39fe1c65f00084e720c78c9e7f0bab, and changed.
//
// A message names the file and the line and never quotes the text: the log is public, and the
// text can hold a private value.

import fs from "node:fs";
import path from "node:path";

export const FOLDER = "changelog.d";
export const USER_TYPES = [
  "added",
  "changed",
  "deprecated",
  "removed",
  "fixed",
  "security",
];
export const TYPES = [...USER_TYPES, "internal", "none"];
export const UPGRADES = ["none", "config", "migration", "format"];
export const LINE_MAX_BYTES = 100;

const NAME = new RegExp(
  `^(${TYPES.join("|")})-([A-Za-z0-9][A-Za-z0-9._-]*)\\.md$`,
);
const REFERENCE = /[A-Za-z0-9_.-]+\/[A-Za-z0-9_.-]+#[0-9]+(?![A-Za-z0-9_])/;
const ONE_REFERENCE = new RegExp(`^${REFERENCE.source}$`);
const ALL_REFERENCES = new RegExp(REFERENCE, "g");
const BARE_NUMBER = /(?<!&)#[0-9]+(?![A-Za-z0-9_])/g;
// GitHub also reads "GH-1" and the address of an issue after such a word. Marks of
// Markdown between the two do not make the text right.
const CLOSING_KEYWORD =
  /\b(?:close[sd]?|fix(?:e[sd])?|resolve[sd]?)\b[*_`]*(?:\s*:\s*|\s+)[*_`[(<]*(?:[\w./-]*#[0-9]+|GH-[0-9]+|https?:\/\/\S+\/(?:issues|pull)\/[0-9]+)/gi;
// Git and gitleaks take a file with a NUL for a binary file and do not read it.
const CONTROL = /[^\P{Cc}\t\n]|[\u2028\u2029]/gu;
const HEADING = /^[\s*+-]*(?:#{1,6}(?:\s|$)|<h[1-6][\s>])|^\s*(?:=+|-+)\s*$/i;

export class CannotCheck extends Error {}

/** The type and slug in a file name, or null when it is not the name of a fragment. */
export function fragmentName(file) {
  const match = NAME.exec(file);
  return match && { type: match[1], slug: match[2] };
}

function decode(bytes) {
  try {
    const text = new TextDecoder("utf-8", { fatal: true }).decode(bytes);
    return text.replaceAll("\r\n", "\n");
  } catch {
    return null;
  }
}

function lineProblem(value) {
  if (/\p{Cc}/u.test(value)) return "holds a control character";
  const size = Buffer.byteLength(value, "utf8");
  if (size <= LINE_MAX_BYTES) return null;
  return `has ${size} bytes, the limit is ${LINE_MAX_BYTES}`;
}

/** Rules for the whole text, head and body. */
function checkText(text, workingName, fail) {
  const each = (part, pattern, message) => {
    for (const match of part.matchAll(pattern)) {
      fail(part.slice(0, match.index).split("\n").length, message);
    }
  };
  each(text, CONTROL, "a control character");
  each(text, CLOSING_KEYWORD, "a closing keyword before a reference");
  // The name of a repository can be the working name.
  const plain = text.replace(ALL_REFERENCES, (found) =>
    " ".repeat(found.length),
  );
  each(plain, BARE_NUMBER, "a bare number, write owner/repo#N");
  // readWorkingName permits only letters, digits, spaces and hyphens, so nothing needs an escape.
  const name = new RegExp(workingName, "gi");
  each(plain, name, 'the working name of the product, write "the app"');
}

/** Reads the lines between the two "---". Returns the fields and the first line of the body. */
function readHead(lines, keys, fail) {
  const fields = new Map();
  if (lines[0] !== "---") return { fields, bodyStart: 0 };
  const end = lines.indexOf("---", 1);
  if (end < 0) {
    fail(1, "the head has no closing line ---");
    return null;
  }
  for (let i = 1; i < end; i++) {
    if (lines[i].trim() === "") continue;
    const colon = lines[i].indexOf(":");
    const key = lines[i].slice(0, Math.max(colon, 0)).trim();
    if (!keys.includes(key)) {
      fail(i + 1, `an unknown key, permitted here: ${keys.join(", ")}`);
    } else if (fields.has(key)) {
      fail(i + 1, `the key ${key} is there twice`);
    } else {
      fields.set(key, { value: lines[i].slice(colon + 1).trim(), line: i + 1 });
    }
  }
  return { fields, bodyStart: end + 1 };
}

function checkHeadline(field, fail) {
  if (!field?.value) {
    fail(field?.line, "the key headline is missing or empty");
    return null;
  }
  const problem = lineProblem(field.value);
  if (problem) fail(field.line, `the headline ${problem}`);
  return field.value;
}

function checkUpgrade(field, type, fail) {
  if (!field) {
    if (USER_TYPES.includes(type)) fail(null, "the key upgrade is missing");
    return ["none"];
  }
  const values = field.value.split(",").map((value) => value.trim());
  if (values.some((value) => !UPGRADES.includes(value))) {
    fail(field.line, `upgrade holds only ${UPGRADES.join(", ")}`);
  } else if (new Set(values).size < values.length) {
    fail(field.line, "upgrade holds a value twice");
  } else if (values.includes("none") && values.length > 1) {
    fail(field.line, "upgrade: none stands alone");
  }
  return values;
}

function checkRefs(field, fail) {
  if (!field) return [];
  const refs = field.value.split(",").map((ref) => ref.trim());
  if (refs.some((ref) => !ONE_REFERENCE.test(ref))) {
    fail(field.line, "refs holds only owner/repo#N, with commas");
  }
  return refs;
}

function readBody(lines, start, fail) {
  let first = true;
  for (let i = start; i < lines.length; i++) {
    const line = lines[i];
    if (line.trim() === "") continue;
    if (HEADING.test(line)) {
      fail(i + 1, "a heading, the release writes all headings");
    } else if (!/^- +\S/.test(line) && (first || !/^\s/.test(line))) {
      fail(i + 1, 'not a part of a list, start with "- " or indent the line');
    }
    first = false;
  }
  return lines.slice(start).join("\n").trim();
}

function parseNone(lines, fail) {
  const text = lines.join("\n").trim();
  if (text.startsWith("---")) fail(1, "a none fragment has no head");
  else if (text.includes("\n")) fail(null, "a none fragment has one line");
  else {
    const problem = lineProblem(text);
    if (problem) fail(null, `the reason ${problem}`);
  }
  return { headline: null, upgrade: ["none"], refs: [], body: text };
}

function parseWithHead(type, lines, fail) {
  const keys = ["upgrade", "refs"];
  if (type !== "internal") keys.unshift("headline");
  const head = readHead(lines, keys, fail);
  if (!head) return {};
  const { fields, bodyStart } = head;
  const headline =
    type === "internal" ? null : checkHeadline(fields.get("headline"), fail);
  const upgrade = checkUpgrade(fields.get("upgrade"), type, fail);
  const refs = checkRefs(fields.get("refs"), fail);
  const body = readBody(lines, bodyStart, fail);
  if (body === "" && type === "internal") {
    fail(null, "an internal fragment needs a body");
  } else if (body === "" && upgrade.some((value) => value !== "none")) {
    fail(null, "the body is missing: say what the operator does");
  }
  return { headline, upgrade, refs, body };
}

/**
 * Reads one fragment. "problems" holds every fault. When it is empty, the other fields are valid:
 * type, slug, headline or null, upgrade, refs and body.
 */
export function parseFragment(file, bytes, workingName) {
  const problems = [];
  const fail = (line, message) =>
    problems.push(line ? `line ${line}: ${message}` : message);
  const name = fragmentName(file);
  if (!name) {
    fail(null, `the name is not <type>-<slug>.md, types: ${TYPES.join(", ")}`);
    return { file, problems };
  }
  const text = decode(bytes);
  if (text === null) {
    fail(null, "the file is not UTF-8 text");
  } else if (text.trim() === "") {
    fail(null, "the file is empty");
  } else {
    checkText(text, workingName, fail);
    const lines = text.split("\n");
    Object.assign(
      name,
      name.type === "none"
        ? parseNone(lines, fail)
        : parseWithHead(name.type, lines, fail),
    );
  }
  return { file, ...name, bytes, problems };
}

/** The path of changelog.d. A link could lead to another place. */
export function fragmentFolder(root) {
  const folder = path.join(root, FOLDER);
  if (!fs.lstatSync(folder, { throwIfNoEntry: false })?.isDirectory()) {
    throw new CannotCheck(`${FOLDER} is not a folder`);
  }
  return folder;
}

/** Everything in changelog.d except README.md, sorted by name. Never throws for a wrong file. */
export function readFolder(root, workingName) {
  const folder = fragmentFolder(root);
  const fragments = [];
  for (const file of fs.readdirSync(folder).sort()) {
    const full = path.join(folder, file);
    const stat = fs.lstatSync(full);
    if (stat.isSymbolicLink()) {
      fragments.push({ file, problems: ["a link is not permitted"] });
    } else if (!stat.isFile()) {
      fragments.push({ file, problems: ["a sub-folder is not permitted"] });
    } else if (file !== "README.md") {
      fragments.push(parseFragment(file, fs.readFileSync(full), workingName));
    }
  }
  return fragments;
}
