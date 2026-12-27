// Trial only: plants one fault after the other. Each must turn its check red.
import { execFileSync } from "node:child_process";
import { readFileSync, writeFileSync } from "node:fs";
const L = "src/app/AppLayout.tsx";
const LINE = "const isWaiting = !isOff && !hasStartScreen;";
const UNIT = ["ui", "npx", ["vitest", "run", "src/app/router", "src/app/shell", "src/app/startHelp"]];
const E2E = ["../e2e", "npx", ["vitest", "run", "refusalLine"]];
const BUILD = ["ui", "sh", ["-c", "npx vite build && node scripts/checkBuild.ts"]];
const FAULTS = [
  ["isWaiting always false", UNIT, L, LINE, "const isWaiting = false;"],
  ["isWaiting ignores the errors", UNIT, L, LINE, "const isWaiting = !isOff;"],
  ["isOff left out", UNIT, L, LINE, "const isWaiting = !hasStartScreen;"],
  ["ANONYMOUS gets public again", UNIT, "src/app/shell/frameOf.ts", 'appState === undefined || appState === "ANONYMOUS"', "appState === undefined"],
  ["the title stays", UNIT, "src/app/startHelp.ts", "  title?.remove();\n", ""],
  ["the exception takes each path", E2E, "../e2e/fixtures/refusalLine.ts", " && path.test(pathname)", ""],
  ["the app draws nothing", BUILD, "src/app/main.tsx", "if (!(await orStartHelp(switchLanguage(language)))) return;", "if ((await orStartHelp(switchLanguage(language))) || container.id) return;"],
  ["the class has another name", BUILD, "index.html", 'class="start-help', 'class="test-help'],
];
function run([folder, command, args]) {
  try {
    execFileSync(command, args, { encoding: "utf8", stdio: "pipe", cwd: folder === "ui" ? "." : folder });
    return null;
  } catch (error) {
    return `${error.stdout}\n${error.stderr}`.replace(/\x1b\[[\d;]*m/g, "").split("\n").filter((l) => /^\s*FAIL |^RED /.test(l));
  }
}
let bad = 0;
for (const check of [UNIT, E2E, BUILD]) if (run(check) !== null) { console.log("TRIAL the start is red", check[2]); bad += 1; }
for (const [title, check, file, old, fresh] of FAULTS) {
  const good = readFileSync(file, "utf8");
  if (good.split(old).length !== 2) { console.log(`TRIAL ${title}: NOT PLANTED`); bad += 1; continue; }
  if (process.argv[2] === "dry") continue;
  writeFileSync(file, good.replace(old, () => fresh));
  const lines = run(check);
  writeFileSync(file, good);
  if (lines === null) bad += 1;
  console.log(`TRIAL ${title}: ${lines === null ? "NOT SEEN" : "red"}`);
  for (const line of [...new Set(lines ?? [])].slice(0, 4)) console.log(`TRIAL    ${line.trim()}`);
}
console.log(`TRIAL ${FAULTS.length} faults, ${bad} bad`);
process.exit(bad === 0 ? 0 : 1);
