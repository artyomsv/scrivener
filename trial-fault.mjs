// Trial, never merge. Plants one fault.
import { readFileSync, writeFileSync } from "node:fs";
const TOLD = "ui/src/app/lockAsTold.ts";
const FAULTS = {
  none: [],
  "set-up-counts-as-open": [[TOLD, "hasSession(user, isInSetUp)", "hasSession(user, true)"]],
  "poll-gives-no-state": [["ui/src/app/watchServer.ts", "lockAsTold(client, before.appState);", "lockAsTold(client);"]],
  "second-refusal-forgets": [[TOLD, ' && running?.isInSetUp !== false;', ";"]],
  "set-up-page-is-strict": [[TOLD, 'before === "SETUP" && running?.isInSetUp !== false', "false"]],
  "lock-after-open-not-seen": [[TOLD, "  client.setQueryData(meQuery.queryKey, user);\n", ""]],
  "hidden-tab-waits": [[TOLD, "wasLocked || isRepeated || document.hidden", "wasLocked || isRepeated"]],
  "hidden-in-between-waits": [[TOLD, "    if (document.hidden) leave();\n", ""]],
  "pagehide-tells-nobody": [[TOLD, '  window.addEventListener("pagehide", leave);\n', ""]],
  "kept-page-tells-nobody": [[TOLD, "    if (lockedPage().isAway === true) leave();\n    else stop();", "    stop();"]],
  "locked-page-asks": [[TOLD, "wasLocked || isRepeated || document.hidden", "isRepeated || document.hidden"]],
};
for (const [file, good, bad] of FAULTS[process.argv[2]]) {
  const text = readFileSync(file, "utf8");
  if (text.split(good).length !== 2) throw new Error(`not once in ${file}: ${good}`);
  writeFileSync(file, text.replace(good, () => bad));
  console.log(`planted in ${file}`);
}
