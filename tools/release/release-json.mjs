#!/usr/bin/env node
// Writes and checks release.json, the only thing that a deployment reads first (part 11, section
// 11.2).
//
//   node tools/release/release-json.mjs <command>, see USAGE
//
// Exit code 0: all is right. 1: an input or a file is wrong. 2: wrong use, or a source could not be
// read. It works on the commit of the repository that holds this file. No libraries.

import path from "node:path";
import { fileURLToPath } from "node:url";
import { parseArgs } from "node:util";
import { CannotCheck } from "../changelog/fragments.mjs";
import { checkFile, makeRelease } from "./make.mjs";
import { Refused } from "./sources.mjs";

const USAGE = `usage: release-json.mjs <command>
  write <version> --candidate <candidate.json> --full-run <run> --files <folder>
                       prints release.json. The folder holds all other files of the release
  write <version> --dry-run [the same options]
                       each option that is missing gives zeros
  check <file>         the file has the form of the schema`;

const root = path.resolve(
  path.dirname(fileURLToPath(import.meta.url)),
  "../..",
);

/** What write gets, or null for a wrong use. */
function writeInputs(args) {
  const text = { type: "string" };
  const options = {
    candidate: text,
    "full-run": text,
    files: text,
    "dry-run": { type: "boolean" },
  };
  let values;
  try {
    ({ values } = parseArgs({ args, options }));
  } catch {
    return null;
  }
  const { candidate, files, "full-run": fullRun, "dry-run": dry } = values;
  const all = [candidate, files, fullRun];
  if (all.includes("") || (!dry && all.includes(undefined))) return null;
  if (fullRun !== undefined && !/^[1-9][0-9]{0,14}$/.test(fullRun)) return null;
  return { candidate, files, fullRun: fullRun && Number(fullRun) };
}

/** Returns the exit code and the text to print, or null for a wrong use. */
function start([command, first, ...args]) {
  if (first === undefined || first.startsWith("-")) return null;
  if (command === "check" && args.length === 0) {
    const lines = checkFile(root, first);
    if (lines.length > 0) throw new Refused(...lines);
    return "release.json has the form of its schema\n";
  }
  const inputs = command === "write" ? writeInputs(args) : null;
  return inputs && makeRelease(root, first, inputs, new Date());
}

try {
  const text = start(process.argv.slice(2));
  if (text === null) {
    console.error(USAGE);
    process.exitCode = 2;
  } else {
    process.stdout.write(text);
  }
} catch (error) {
  if (error instanceof Refused) {
    console.error(error.lines.join("\n"));
    process.exitCode = 1;
  } else if (error instanceof CannotCheck) {
    console.error(`${error.message}\nrelease-json: nothing was written`);
    process.exitCode = 2;
  } else {
    throw error;
  }
}
