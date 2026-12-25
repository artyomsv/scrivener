// The Flyway files of a commit (part 02, section 15).

import { parts, readBytes } from "../changelog/changes.mjs";
import { git } from "../changelog/programs.mjs";

export const MIGRATIONS = "vault-service/src/main/resources/db/migration/";

/** { files, problems }. A file has its name, number, content ID and text, in the order of numbers. */
export function readMigrations(root, commit) {
  const files = [];
  const problems = [];
  const args = ["ls-tree", "-r", "-z", commit, "--", MIGRATIONS];
  for (const entry of parts(git(root, args))) {
    const [about, path] = entry.split("\t");
    const name = path.slice(MIGRATIONS.length);
    const number = Number(/^V([1-9][0-9]*)__[a-z0-9_]+\.sql$/.exec(name)?.[1]);
    if (!number) problems.push(`${path}: the name of a Flyway file`);
    else if (files.some((file) => file.number === number)) {
      problems.push(`${path}: a number used twice`);
    } else {
      const text = readBytes(root, commit, path).toString("utf8");
      files.push({ name, number, id: about.split(" ")[2], text });
    }
  }
  if (files.length + problems.length === 0) {
    problems.push(`${MIGRATIONS}: no Flyway file`);
  }
  return { files: files.sort((a, b) => a.number - b.number), problems };
}
