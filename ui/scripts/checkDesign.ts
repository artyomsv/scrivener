// Checks the design of the production build in dist/ (part 08, sections 15.2, 15.3 and 20). Needs the
// build of the component page too. Exit code 1: a check is red.
//
//   node scripts/checkDesign.ts
import { designProblems } from "./designRules.ts";
import { readFiles } from "./files.ts";

const problems = designProblems(
  readFiles("dist"),
  readFiles("src/design"),
  readFiles("build/components"),
);
for (const problem of problems) console.error(`RED  design: ${problem}`);
if (problems.length > 0) process.exit(1);
console.log("ok   design: fonts, licences, theme.js and no internal page");
