// The command validate: checks every file in changelog.d and names every wrong one in one run.

import fs from "node:fs";
import path from "node:path";
import { CannotCheck, FOLDER, readFolder } from "./fragments.mjs";
import { findPrivateData } from "./private-data.mjs";

/**
 * The working name (D13), from the sentence in README.md that calls it so. Code must not hold the
 * name (T-ARC-14). Without the sentence the check stops: when the final name is there, remove
 * this rule here and in part 11, section 8.2.
 */
export function readWorkingName(root) {
  const text = fs.readFileSync(path.join(root, "README.md"), "utf8");
  const match = /"([A-Za-z0-9 -]+)" is a working name\./.exec(text);
  if (!match) throw new CannotCheck("README.md does not say the working name");
  return match[1];
}

/** One line for each fault of the fragments. */
export function problemLines(fragments) {
  return fragments.flatMap(({ file, problems }) =>
    problems.map((problem) => `${FOLDER}/${file}: ${problem}`),
  );
}

/** One line for each fault, also for private data. Throws CannotCheck. */
export function fragmentProblems(root, fragments) {
  const lines = problemLines(fragments);
  try {
    const readable = fragments.filter((fragment) => fragment.bytes);
    const script = path.join(root, "ci", "secret-scan.sh");
    for (const { file, rule, line } of findPrivateData(readable, script)) {
      lines.push(`${FOLDER}/${file}: line ${line}: private data, rule ${rule}`);
    }
  } catch (error) {
    if (!(error instanceof CannotCheck)) throw error;
    // The other faults must not get lost.
    throw new CannotCheck([...lines, error.message].join("\n"));
  }
  return lines;
}

/** Returns the exit code, 0 or 1, and the lines to print. Throws CannotCheck. */
export function validate(root) {
  const fragments = readFolder(root, readWorkingName(root));
  const lines = fragmentProblems(root, fragments);
  if (lines.length > 0) return { code: 1, lines };
  return { code: 0, lines: [`${fragments.length} fragments are valid`] };
}
