#!/usr/bin/env node
// The changelog tool (part 11, section 8.3). Rules for authors: changelog.d/README.md.
//
//   node tools/changelog/changelog.mjs validate   checks every file in changelog.d
//
// Exit code 0: all is right. 1: a file is wrong. 2: wrong use, or the check could not run.
// It works on the repository that holds this file, from any current folder. No libraries.

import path from "node:path";
import { fileURLToPath } from "node:url";
import { CannotCheck } from "./fragments.mjs";
import { validate } from "./validate.mjs";

const root = path.resolve(
  path.dirname(fileURLToPath(import.meta.url)),
  "../..",
);
const args = process.argv.slice(2);

if (args.length !== 1 || args[0] !== "validate") {
  console.error("usage: changelog.mjs validate");
  process.exitCode = 2;
} else {
  try {
    const { code, lines } = validate(root);
    (code === 0 ? console.log : console.error)(lines.join("\n"));
    process.exitCode = code;
  } catch (error) {
    if (!(error instanceof CannotCheck)) throw error;
    console.error(`${error.message}\nchangelog: the check is not complete`);
    process.exitCode = 2;
  }
}
