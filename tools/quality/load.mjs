// Reads the question sets, the list of official files and the pass marks of the specification.

import fs from "node:fs";
import path from "node:path";

/** The check could not run. This is never the same as "no fault". */
export class CannotCheck extends Error {}

export const FILES = {
  E3: "e3-rules.json",
  E4: "e4-no-source.json",
  E5: "e5-bad-text.json",
};
const FOLDER = "testdata/quality";
const LIST = "testdata/official/SOURCES.md";
const SPEC = "docs/spec/06-ai-analyst.md";

function read(root, file) {
  try {
    return fs.readFileSync(path.join(root, file), "utf8");
  } catch (error) {
    throw new CannotCheck(`cannot read ${file}: ${error.code}`);
  }
}

function parse(file, text) {
  try {
    return JSON.parse(text);
  } catch (error) {
    throw new CannotCheck(`${file} is not JSON: ${error.message}`);
  }
}

/** Reads the first two groups of each match as key and value. An empty result is a broken search. */
function table(file, text, row) {
  const found = [...text.matchAll(row)].map(([, key, value]) => [key, value]);
  if (found.length === 0) throw new CannotCheck(`no table row in ${file}`);
  return Object.fromEntries(found);
}

export function load(root) {
  const texts = {};
  const sets = {};
  for (const [name, file] of Object.entries(FILES)) {
    texts[name] = read(root, `${FOLDER}/${file}`);
    sets[name] = parse(file, texts[name]);
  }
  return {
    set: parse("set.json", read(root, `${FOLDER}/set.json`)),
    sets,
    texts,
    // File name and SHA-256 of each official file
    hashes: table(
      LIST,
      read(root, LIST),
      /^\| `([^`]+)` \|.*\| `([0-9a-f]{64})` \|/gm,
    ),
    // Number and pass mark of each metric in section 18.2
    passMarks: table(
      SPEC,
      read(root, SPEC),
      /^\| (M\d+) \|[^|]*\|[^|]*\| ([^|]*) \|$/gm,
    ),
  };
}
