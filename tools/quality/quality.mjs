#!/usr/bin/env node
// Checks the question sets in testdata/quality. Rules for authors: testdata/quality/README.md.
//
//   node tools/quality/quality.mjs check            form, rules and the frozen state. CI runs it
//   node tools/quality/quality.mjs pages <folder>   looks for the words of each case in the official
//                                                   files. "ci/official-samples.sh load <folder>"
//                                                   loads them. It needs the program pdftotext
//
// Exit code 0: all is right. 1: a fault. 2: wrong use, or the check could not run. No libraries.

import path from "node:path";
import { fileURLToPath } from "node:url";
import { check } from "./check.mjs";
import { CannotCheck, load } from "./load.mjs";
import { checkPages, readPages } from "./pages.mjs";

const USAGE = "usage: quality.mjs check | pages <folder>";
const root = path.resolve(
  path.dirname(fileURLToPath(import.meta.url)),
  "../..",
);

/** Returns the faults, or null for a wrong use. */
function start([command, ...args]) {
  if (command === "check" && args.length === 0) return check(load(root));
  if (command !== "pages" || args.length !== 1) return null;
  const data = load(root);
  return checkPages(data, readPages(data, args[0]));
}

try {
  const faults = start(process.argv.slice(2));
  if (faults === null) throw new CannotCheck(USAGE);
  for (const fault of faults) console.error(fault);
  if (faults.length === 0) console.log("ok   the question sets");
  process.exitCode = faults.length === 0 ? 0 : 1;
} catch (error) {
  if (!(error instanceof CannotCheck)) throw error;
  console.error(`quality: ${error.message}`);
  process.exitCode = 2;
}
