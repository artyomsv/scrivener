#!/usr/bin/env node
// The changelog tool (part 11, section 8.3). Rules for authors: changelog.d/README.md.
//
//   node tools/changelog/changelog.mjs <command>, see USAGE
//
// Exit code 0: all is right. 1: a file is wrong or missing. 2: wrong use, or the check could not
// run. It works on the repository that holds this file, from any current folder. No libraries.

import path from "node:path";
import { fileURLToPath } from "node:url";
import { parseArgs } from "node:util";
import { CannotCheck } from "./fragments.mjs";
import { gate } from "./gate.mjs";
import { newFragment } from "./new.mjs";
import { validate } from "./validate.mjs";
import { next } from "./versions.mjs";

const USAGE = `usage: changelog.mjs <command>
  new <type> <slug> <text>        writes a new fragment
  validate                        checks every file in changelog.d
  gate --base <id> --head <id> [--author <name>]
                                  a changed product file needs a new fragment
  next                            prints the smallest permitted version`;

const root = path.resolve(
  path.dirname(fileURLToPath(import.meta.url)),
  "../..",
);

/** The options of gate, or null when they are wrong. */
function gateOptions(args) {
  const text = { type: "string" };
  try {
    const options = { base: text, head: text, author: text };
    const { values } = parseArgs({ args, options });
    return values.base && values.head ? values : null;
  } catch {
    return null;
  }
}

/** Returns the exit code and the lines to print, or null for a wrong use. */
function start([command, ...args]) {
  if (command === "validate" && args.length === 0) return validate(root);
  if (command === "next" && args.length === 0) return next(root);
  if (command === "new" && args.length === 3) return newFragment(root, ...args);
  if (command !== "gate") return null;
  const options = gateOptions(args);
  return options && gate(root, options.base, options.head, options.author);
}

try {
  const { code, lines } = start(process.argv.slice(2)) ?? {
    code: 2,
    lines: [USAGE],
  };
  (code === 0 ? console.log : console.error)(lines.join("\n"));
  process.exitCode = code;
} catch (error) {
  if (!(error instanceof CannotCheck)) throw error;
  console.error(`${error.message}\nchangelog: the check is not complete`);
  process.exitCode = 2;
}
