// Checks the files of the production build in dist/: names with a hash, no source map, and the sizes
// of part 08, section 20. Exit code 1: a check is red.
//
//   node scripts/checkBudgets.ts
import { budgets, fileProblems } from "./budgets.ts";
import { readFiles } from "./files.ts";

const files = readFiles("dist");
for (const { name, bytes, max } of budgets(files)) {
  console.log(`size ${name}: ${String(bytes)} of ${String(max)} bytes`);
}
const problems = fileProblems(files);
for (const problem of problems) console.error(`RED  files: ${problem}`);
if (problems.length > 0) process.exit(1);
console.log("ok   files: names, source maps and budgets");
