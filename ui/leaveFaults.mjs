// Trial only: plants one fault after the other. Each must turn the tests red.
import { execFileSync } from "node:child_process";
import { readFileSync, writeFileSync } from "node:fs";
const G = "src/app/LeavingGate.tsx";
const L = "src/design/forms/useLeaving.ts";
const FAULTS = [
  ["no gate", G, "      exit.isHeld(),", "      exit.isHeld() && false,"],
  [
    "the gate stops also a jump of the app",
    G,
    "      historyAction !== NavigationType.Replace &&\n",
    "",
  ],
  [
    "the gate asks without unsaved input",
    L,
    "    if (!isUnsaved) return undefined;\n    return exit",
    "    return exit",
  ],
  [
    "Stay leaves the page",
    G,
    "if (!isOver) blocker.reset();",
    "if (!isOver) blocker.proceed();",
  ],
  ["Stay does not free the router", G, "if (!isOver) blocker.reset();", ""],
  ["the way that waits is not forgotten", G, "      forget();\n", ""],
  [
    "the old go on is called, and nothing is forgotten",
    G,
    "      isOver = true;\n      forget();\n",
    "",
  ],
  [
    "the open question stays",
    L,
    "        setTask((task) => (task === asked ? null : task));\n",
    "",
  ],
  [
    "the sentence of the wait stays",
    L,
    "        waiting.current = null;\n        setWaiting(false);\n      };",
    "        waiting.current = null;\n      };",
  ],
];
const TESTS = ["src/app/LeavingGate"];
function isGreen() {
  try {
    execFileSync("npx", ["vitest", "run", ...TESTS], {
      encoding: "utf8",
      stdio: "pipe",
    });
    return { isGreen: true, failed: [] };
  } catch (error) {
    const lines = `${error.stdout}\n${error.stderr}`.replace(/\x1b\[[\d;]*m/g, "").split("\n");
    return {
      isGreen: false,
      failed: [...new Set(lines.filter((l) => /^\s*FAIL /.test(l)))],
    };
  }
}
if (process.argv[2] === "dry") {
  for (const [title, file, old] of FAULTS) {
    const n = readFileSync(file, "utf8").split(old).length - 1;
    if (n !== 1) console.log(`${title}: found ${n} times`);
  }
  process.exit();
}
let bad = 0;
if (!isGreen().isGreen) {
  console.log("TRIAL the start is red");
  process.exit(1);
}
console.log("TRIAL the start is green");
for (const [title, file, old, fresh] of FAULTS) {
  const good = readFileSync(file, "utf8");
  if (good.split(old).length !== 2) {
    console.log(`TRIAL ${title}: NOT PLANTED`);
    bad += 1;
    continue;
  }
  writeFileSync(
    file,
    good.replace(old, () => fresh),
  );
  const result = isGreen();
  writeFileSync(file, good);
  if (result.isGreen) bad += 1;
  console.log(`TRIAL ${title}: ${result.isGreen ? "NOT SEEN" : "red"}`);
  for (const line of result.failed.slice(0, 3))
    console.log(`TRIAL    ${line.trim()}`);
}
console.log(`TRIAL ${FAULTS.length} faults, ${bad} not seen`);
process.exit(bad === 0 ? 0 : 1);
