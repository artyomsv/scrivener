// Trial, never merge. Plants one fault.
import { readFileSync, writeFileSync } from "node:fs";
const TOLD = "ui/src/app/lockAsTold.ts";
const QUESTION = "ui/src/app/vaultQuestion.ts";
const FAULTS = {
  none: [],
  "old-watch": [["ui/src/app/watchVaultEnd.ts", "    isStopped = true;\n", ""]],
  "no-wait": [[QUESTION, "const WAIT_FOR_COOKIE = 300;", "const WAIT_FOR_COOKIE = 0;"]],
  "open-still-tells": [[TOLD, "hasSession(user)) openAgain(client);", 'hasSession(user)) {\n      openAgain(client);\n      tellTabs("locked");\n    }']],
  "silence-tells-nobody": [[QUESTION, "    () => {\n      answer(undefined);\n    },", "    () => {\n      stop();\n    },"]],
  "real-lock-not-told": [[TOLD, '    else tellTabs("locked");\n', ""]],
  circle: [[TOLD, "const BELIEVED_AFTER = 60_000;", "const BELIEVED_AFTER = 0;"]],
  "fade-at-the-end": [
    ["ui/src/design/primitives/SidePanel.module.css", "  transition: none;", "  color: inherit;"],
    ["ui/src/design/primitives/DialogFrame.module.css", "  transition: none;", "  color: inherit;"],
  ],
};
for (const [file, good, bad] of FAULTS[process.argv[2]]) {
  const text = readFileSync(file, "utf8");
  if (text.split(good).length !== 2) throw new Error(`not once in ${file}: ${good}`);
  writeFileSync(file, text.replace(good, () => bad));
  console.log(`planted in ${file}`);
}
