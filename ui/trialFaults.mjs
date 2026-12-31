// Trial only: plants one fault after the other. Each must turn its check red.
import { spawnSync } from "node:child_process";
import { readFileSync, writeFileSync } from "node:fs";
const L = "src/app/AppLayout.tsx";
const F = "src/app/shell/frameOf.ts";
const LINE = "const isWaiting = !isOff && !hasStartScreen;";
const FAULTS = [
  ["1 the rule of master: ANONYMOUS always moves", F, "hasNoPlace && isWaiting", '(appState === "ANONYMOUS" || (hasNoPlace && isWaiting))'],
  ["2 a start screen counts as waiting", L, LINE, "const isWaiting = !isOff;"],
  ["3 Page not found counts as waiting", L, LINE, "const isWaiting = !hasStartScreen;"],
  ["4 nothing waits", L, LINE, "const isWaiting = false;"],
  ["5 ANONYMOUS never moves", F, 'appState === undefined || appState === "ANONYMOUS"', "appState === undefined"],
  ["6 a fault of the settings does not count for a known user", L, "isWaiting,\n    question,\n  };\n}", "isWaiting: true,\n    question,\n  };\n}"],
];
function run() {
  const { status, stdout, stderr } = spawnSync("npx", ["vitest", "run", "src/app/router", "src/app/shell", "src/app/startHelp"], { encoding: "utf8" });
  const lines = `${stdout}\n${stderr}`.replace(/\x1b\[[\d;]*m/g, "").split("\n");
  return { status, lines: [...new Set(lines.filter((l) => /^\s*(FAIL |Tests |Test Files |(Assertion|TestingLibraryElement)?Error: )/.test(l)).map((l) => l.trim().slice(0, 220)))] };
}
let bad = 0;
const good = run();
console.log(`TRIAL without a fault: ${good.status === 0 ? "green" : "RED"}`, good.lines.join(" | "));
if (good.status !== 0) bad += 1;
for (const [title, file, old, fresh] of FAULTS) {
  const text = readFileSync(file, "utf8");
  if (text.split(old).length !== 2) { console.log(`TRIAL ${title}: NOT PLANTED`); bad += 1; continue; }
  writeFileSync(file, text.replace(old, () => fresh));
  const { status, lines } = run();
  writeFileSync(file, text);
  if (status === 0) bad += 1;
  console.log(`TRIAL ${title}: ${status === 0 ? "NOT SEEN" : "red"}`);
  for (const line of lines) console.log(`TRIAL    ${line}`);
}
console.log(`TRIAL ${FAULTS.length} faults, ${bad} bad`);
process.exit(bad === 0 ? 0 : 1);
