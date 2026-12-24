// Reads two commits for the gate. It never reads the files in the folder: on a pull request GitHub
// puts a merge with master there.

import path from "node:path";
import { CannotCheck, FOLDER, fragmentName } from "./fragments.mjs";
import { git, run } from "./programs.mjs";

// This repository uses SHA-256 (part 11, section 13).
const FULL_ID = /^[0-9a-f]{64}$/;
const NO_COMMIT = /^0+$/;

function checkId(name, id) {
  if (!FULL_ID.test(id)) {
    throw new CannotCheck(`${name} is not a full commit ID of 64 characters`);
  }
}

/** The parts of a list that Git ends with NUL. Only this form has each name as it is. */
export function parts(output) {
  return output.split("\0").slice(0, -1);
}

/** Files that differ, with A, D, M or T. By default a rename is a D and an A. */
function diff(root, from, to, renames = "--no-renames", place = []) {
  const args = ["diff-tree", "-r", "-z", "--name-status", renames, from, to];
  const list = parts(git(root, [...args, "--", ...place]));
  const changes = [];
  while (list.length > 0) {
    const status = list.shift()[0];
    if (status === "R") list.shift();
    changes.push({ status, path: list.shift() });
  }
  return changes;
}

/**
 * The commit before the changes, or null when there is none: then every file is new. Work that came
 * to master after the branch started does not count, as on the page of the pull request.
 */
export function startOf(root, base, head) {
  checkId("--head", head);
  if (NO_COMMIT.test(base)) return null;
  checkId("--base", base);
  return git(root, ["merge-base", base, head]).trim();
}

export function listFiles(root, commit, place = []) {
  const args = ["ls-tree", "-r", "-z", "--name-only", commit, "--"];
  return parts(git(root, [...args, ...place]));
}

export function readChanges(root, start, head) {
  if (start !== null) return diff(root, start, head);
  return listFiles(root, head).map((file) => ({ status: "A", path: file }));
}

/** The names of new fragments. A fragment with only a new name is an old one. */
export function addedFragments(root, start, head) {
  const changes =
    start === null
      ? readChanges(root, start, head)
      : diff(root, start, head, "--find-renames", [`${FOLDER}/`]);
  return changes
    .filter(({ status }) => status === "A")
    .filter(({ path: file }) => path.posix.dirname(file) === FOLDER)
    .map(({ path: file }) => path.posix.basename(file))
    .filter(fragmentName);
}

/** The bytes of a file in a commit. */
export function readBytes(root, commit, file) {
  const args = ["cat-file", "blob", `${commit}:${file}`];
  return git(root, args, { encoding: "buffer" });
}

/** Each place of a pattern in the text files of a commit: its file and the text that fits. */
export function search(root, commit, pattern) {
  const args = ["grep", "-z", "-I", "-o", "-E", "--no-color"];
  args.push("--no-line-number", "--no-column", "-e", pattern, commit);
  const result = run(root, "git", args);
  // 1 means that nothing was found.
  if (result.status !== 0 && result.status !== 1) {
    throw new CannotCheck(`git grep ended with ${result.status}`);
  }
  return result.stdout
    .split("\n")
    .filter((line) => line !== "")
    .map((line) => {
      const [place, text] = line.split("\0");
      return { path: place.slice(commit.length + 1), text };
    });
}
