// Starts Git and Bash. A program that does not run or ends badly is never an answer.

import { spawnSync } from "node:child_process";
import { CannotCheck } from "./fragments.mjs";

const MAX_OUTPUT_BYTES = 256 * 1024 * 1024;

/** Runs a program to its end. "options" are those of spawnSync, "env" is added to our own. */
export function run(folder, command, args, options = {}) {
  // A Git hook sets GIT_DIR and GIT_INDEX_FILE, which point to the real repository.
  const env = Object.fromEntries(
    Object.entries(process.env).filter(([name]) => !name.startsWith("GIT_")),
  );
  const result = spawnSync(command, args, {
    encoding: "utf8",
    timeout: 120_000,
    maxBuffer: MAX_OUTPUT_BYTES,
    ...options,
    cwd: folder,
    env: { ...env, ...options.env },
  });
  if (result.error) {
    throw new CannotCheck(`${command} did not run: ${result.error.message}`);
  }
  return result;
}

/** Runs Git and returns what it prints. */
export function git(folder, args, options = {}) {
  const result = run(folder, "git", args, options);
  if (result.status !== 0) {
    const reason = String(result.stderr).trim();
    throw new CannotCheck(
      `git ${args[0]} ended with ${result.status}: ${reason}`,
    );
  }
  return result.stdout;
}
