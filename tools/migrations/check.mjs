#!/usr/bin/env node
// Prints the way back of each Flyway file in the commit HEAD (part 11, section 11.6).
// ci/migration-check.sh starts it. Exit code 0: all is right. 1: a file breaks older versions and
// does not say it. 2: the files could not be read. No libraries.

import path from "node:path";
import { fileURLToPath } from "node:url";
import { CannotCheck } from "../changelog/fragments.mjs";
import { readAge } from "./classes.mjs";
import { readMigrations } from "./files.mjs";

const root = path.resolve(
  path.dirname(fileURLToPath(import.meta.url)),
  "../..",
);

/** Returns the lines to print and the problems. */
function check() {
  const { files, problems } = readMigrations(root, "HEAD");
  if (problems.length > 0) return { lines: [], problems };
  const age = readAge(files);
  const lines = age.files.flatMap(({ name, wayBack, reasons }) => [
    `${name}: ${wayBack}`,
    ...reasons.map(({ line, reason }) => `  line ${line}: ${reason}`),
  ]);
  if (age.oldest !== null) lines.push(`oldest app schema: ${age.oldest}`);
  return { lines, problems: age.problems };
}

try {
  const { lines, problems } = check();
  if (lines.length > 0) console.log(lines.join("\n"));
  if (problems.length > 0) {
    console.error(problems.join("\n"));
    process.exitCode = 1;
  }
} catch (error) {
  if (!(error instanceof CannotCheck)) throw error;
  console.error(`${error.message}\nmigration-check: the check is not complete`);
  process.exitCode = 2;
}
