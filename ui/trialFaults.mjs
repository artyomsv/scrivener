// Trial only: plants one fault after the other. Each must turn the tests red.
import { execFileSync } from "node:child_process";
import { readFileSync, writeFileSync } from "node:fs";
const Q = "src/session/pendingFiles.ts";
const S = "src/session/sendFile.ts";
const O = "src/session/fileOwner.ts";
const U = "src/api/upload.ts";
const FAULTS = [
  ["no question before a try", S, "  const { signal } = now;\n  await requireOwner(signal);\n", "  const { signal } = now;\n"],
  ["an answer from before the unlock counts", O, "    if (asked !== question) continue;\n", ""],
  ["the old answer stays after an unlock", O, "watchLockedPage(() => {\n  question = undefined;\n});", ""],
  ["an answer counts for an hour", O, "FRESH_MILLISECONDS = 5000", "FRESH_MILLISECONDS = 3_600_000"],
  ["each file asks", O, "FRESH_MILLISECONDS = 5000", "FRESH_MILLISECONDS = 4000"],
  ["an answer that is old when it arrives counts", O, "    if (isFresh(asked)) return;", "    return;"],
  ["no question after the one about an old upload", S, "    await requireOwner(signal);\n    signal.throwIfAborted();\n  }", "  }"],
  ["a long pause keeps the place", S, "code === \"too_many_requests\" && retryAfterSeconds > LONGEST_PAUSE_SECONDS", "false"],
  ["a short pause loses the place", S, "retryAfterSeconds > LONGEST_PAUSE_SECONDS", "retryAfterSeconds >= LONGEST_PAUSE_SECONDS"],
  ["service_unavailable keeps the place", S, "  if (code === \"service_unavailable\") return true;\n", ""],
  ["the running file keeps its long pauses", Q, "  } else if (isOfLock(fault)) {\n    sending.outages = 0;\n", "  } else if (isOfLock(fault)) {\n"],
  ["the resting file keeps its long pauses", Q, "  } catch {\n    sending.outages = 0;\n  }", "  } catch {\n    // TEST\n  }"],
  ["nobody hears that files were removed", Q, "  if (files.length > 0) isOtherLogin = true;\n", ""],
  ["the page says it without files", Q, "if (files.length > 0) isOtherLogin", "isOtherLogin"],
  ["the text never goes away", Q, "  isOtherLogin = false;\n  if (!takeOwner", "  if (!takeOwner"],
  ["a logout leaves the text", Q, "  isOtherLogin = false;\n  dropAll();", "  dropAll();"],
  ["another login only stops one file", Q, "  if (fault instanceof OtherLogin) {\n    dropFilesOfOtherLogin();", "  if (fault instanceof OtherLogin) {"],
  ["a refused file stays without an answer", Q, "    else if (queue.size === 0) dropPendingFiles();\n", ""],
  ["files of two logins stand together", Q, "  if (!takeOwner(loginMark)) dropFilesOfOtherLogin();", "  takeOwner(loginMark);"],
];
const TESTS = ["src/api/upload", "src/api/apiFetch", "src/session/pendingFiles", "src/app/logOut", "src/app/startReactions", "src/app/pageLockEvents"];
function isGreen() {
  try {
    execFileSync("npx", ["vitest", "run", ...TESTS], { encoding: "utf8", stdio: "pipe" });
    return { isGreen: true, failed: [] };
  } catch (error) {
    const lines = `${error.stdout}\n${error.stderr}`.replace(/\x1b\[[\d;]*m/g, "").split("\n");
    return { isGreen: false, failed: [...new Set(lines.filter((l) => /^\s*FAIL /.test(l)))] };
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
if (!isGreen().isGreen) { console.log("TRIAL the start is red"); process.exit(1); }
console.log("TRIAL the start is green");
for (const [title, file, old, fresh] of FAULTS) {
  const good = readFileSync(file, "utf8");
  if (good.split(old).length !== 2) { console.log(`TRIAL ${title}: NOT PLANTED`); bad += 1; continue; }
  writeFileSync(file, good.replace(old, () => fresh));
  const result = isGreen();
  writeFileSync(file, good);
  if (result.isGreen) bad += 1;
  console.log(`TRIAL ${title}: ${result.isGreen ? "NOT SEEN" : "red"}`);
  for (const line of result.failed.slice(0, 3)) console.log(`TRIAL    ${line.trim()}`);
}
console.log(`TRIAL ${FAULTS.length} faults, ${bad} not seen`);
process.exit(bad === 0 ? 0 : 1);
