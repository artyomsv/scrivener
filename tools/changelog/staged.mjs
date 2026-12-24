// The command "validate --staged" for ci/hooks/pre-commit. It reads the staged files and not the
// folder: a file can be right in the folder and wrong in the commit.
//
// It does not look for private data. The hook runs ci/secret-scan.sh on the same files.

import path from "node:path";
import { parts } from "./changes.mjs";
import { FOLDER, parseFragment } from "./fragments.mjs";
import { git } from "./programs.mjs";
import { problemLines, readWorkingName } from "./validate.mjs";

const NORMAL_FILE = /^100/;

/** Each staged file of the folder: its mode, object ID and path. */
function stagedFiles(root) {
  // "git commit --all" gives the hook another index than the one of the repository.
  const index = process.env.GIT_INDEX_FILE;
  const options = index ? { env: { GIT_INDEX_FILE: index } } : {};
  const args = ["ls-files", "--stage", "-z", "--", FOLDER];
  return parts(git(root, args, options)).map((entry) => {
    const tab = entry.indexOf("\t");
    const [mode, id] = entry.slice(0, tab).split(" ");
    return {
      mode,
      id,
      file: path.posix.relative(FOLDER, entry.slice(tab + 1)),
    };
  });
}

export function validateStaged(root) {
  const workingName = readWorkingName(root);
  const fragments = stagedFiles(root)
    .filter(({ mode, file }) => file !== "README.md" || !NORMAL_FILE.test(mode))
    .map(({ mode, id, file }) => {
      if (!NORMAL_FILE.test(mode) || file.includes("/")) {
        // The name is not safe to print: only the check of a name permits no line break.
        const name = file.replace(/\p{Cc}/gu, "?");
        return { file: name, problems: ["only files, no link and no folder"] };
      }
      const bytes = git(root, ["cat-file", "blob", id], { encoding: "buffer" });
      return parseFragment(file, bytes, workingName);
    });
  const lines = problemLines(fragments);
  if (lines.length > 0) return { code: 1, lines };
  return { code: 0, lines: [`${fragments.length} staged fragments are valid`] };
}
