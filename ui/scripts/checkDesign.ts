// Checks the design of the production build in dist/ (part 08, sections 15.2, 15.3 and 20). Needs the
// build of the component page too. Exit code 1: a check is red.
//
//   node scripts/checkDesign.ts
import { readdirSync, readFileSync } from "node:fs";
import path from "node:path";
import { designProblems, type Files } from "./designRules.ts";

const ROOT = path.resolve(import.meta.dirname, "..");

function read(folder: string): Files {
  const start = path.join(ROOT, folder);
  const files = readdirSync(start, { recursive: true, withFileTypes: true })
    .filter((entry) => entry.isFile())
    .map((entry) => path.join(entry.parentPath, entry.name));
  return new Map(
    files.map((file) => [
      path.relative(start, file).replaceAll("\\", "/"),
      readFileSync(file),
    ]),
  );
}

const problems = designProblems(
  read("dist"),
  read("src/design"),
  read("build/components"),
);
for (const problem of problems) console.error(`RED  design: ${problem}`);
if (problems.length > 0) process.exit(1);
console.log("ok   design: fonts, licences, theme.js and no internal page");
