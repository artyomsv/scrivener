// Trial, never merge. Says who locks the page in watchServer.test.ts.
import { readFileSync, writeFileSync } from "node:fs";
function change(file, good, bad) {
  const text = readFileSync(file, "utf8");
  if (text.split(good).length !== 2) throw new Error(`not once in ${file}: ${good}`);
  writeFileSync(file, text.replace(good, () => bad));
}
const LOG = "((globalThis as any).TEST_trace ??= [])";
change("ui/src/session/lockedPage.ts", "  current = next;\n",
  `  ${LOG}.push("page " + JSON.stringify(next) + " at " + performance.now() + " " + String(new Error().stack).split("\\n").slice(2, 9).join(" | "));\n  current = next;\n`);
change("ui/src/app/newSession.ts", "  // For good: a clock that jumps back must not start it again.\n",
  `  ${LOG}.push("wait over: passed " + passed + " page " + (made.page !== lockedPage()) + " answers " + made.answers + " " + answersOf(client) + " at " + performance.now() + " " + String(new Error().stack).split("\\n").slice(2, 9).join(" | "));\n`);
change("ui/src/app/watchServer.test.ts", "function expectOpen(isOpen: boolean): void {\n",
  `function expectOpen(isOpen: boolean): void {\n  if (lockedPage().isLocked === isOpen) console.log("TRACE " + String(expect.getState().currentTestName) + " now " + performance.now() + "\\n" + ${LOG}.slice(-8).join("\\n"));\n`);
change("ui/src/app/watchServer.test.ts", "beforeEach(() => {\n",
  `beforeEach(() => {\n  ${LOG}.push("TEST " + String(expect.getState().currentTestName));\n`);
