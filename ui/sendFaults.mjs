// Trial only: plants one fault after the other. Each must turn the tests red.
import { execFileSync } from "node:child_process";
import { readFileSync, writeFileSync } from "node:fs";
const Q = "src/session/pendingFiles.ts";
const U = "src/api/upload.ts";
const FAULTS = [
  ["four at the same time", Q, "const PARALLEL = 3;", "const PARALLEL = 4;"],
  [
    "a repeat counts as an action",
    Q,
    "userAction && failures === 0",
    "userAction",
  ],
  ["each file counts as an action", Q, "    userAction = false;\n", ""],
  [
    "a late start counts as an action",
    Q,
    "  startWaiting();\n}\n\n/** A file that starts later",
    "  startWaiting(true);\n}\n\n/** A file that starts later",
  ],
  [
    "a new key for each try",
    Q,
    "sending.announcement ??= {",
    "sending.announcement = {",
  ],
  [
    "an old announcement stays",
    Q,
    "    sending.announcement = undefined;\n",
    "",
  ],
  [
    "no question for an old upload",
    Q,
    "    if (old.uploadId !== undefined && (await hasArrived(old.uploadId, signal)))\n      return;\n",
    "",
  ],
  [
    "a deleted upload is an error",
    U,
    'if (fault instanceof ApiFault && fault.code === "not_found") return null;',
    "",
  ],
  [
    "the hour ends during the call",
    Q,
    '(isConflict || code === "not_found") && isOld(announcement)',
    "isConflict && isOld(announcement)",
  ],
  [
    "no question after a conflict",
    Q,
    "if (await hasArrived(uploadId, signal)) return;",
    "",
  ],
  [
    "a changed file goes on for ever",
    Q,
    'if (fault.code === "network") await requireSameFile(sending.file);',
    "",
  ],
  ["no longer pauses", Q, "2 ** failures", "1"],
  [
    "the pause of the service does not count",
    Q,
    "fault.retryAfterSeconds ?? 0",
    "0",
  ],
  [
    "a lock refuses the files",
    Q,
    'return fault instanceof DOMException && fault.name === "AbortError";',
    "return false;",
  ],
  [
    "a locked page sends",
    Q,
    "return isLocked || isAway !== undefined;",
    "return isAway !== undefined;",
  ],
  [
    "nothing goes on after the unlock",
    Q,
    "watchLockedPage(() => {\n  startWaiting();\n});",
    "watchLockedPage(() => undefined);",
  ],
  [
    "a sent file stays after a lock",
    Q,
    'show(files.filter(({ state }) => state !== "SENT"));',
    "",
  ],
  [
    "the pause does not end at a lock",
    Q,
    '    signal.addEventListener("abort", stop, { once: true });\n',
    "",
  ],
  ["a removed file goes on", Q, "  sending?.removal.abort();\n", ""],
  [
    "a dropped file goes on",
    Q,
    "  for (const { removal } of dropped) removal.abort();\n",
    "",
  ],
  ["a redirect counts as an answer", U, " || call.responseURL !== asked", ""],
  [
    "a lock does not stop the call",
    U,
    '    signal.addEventListener("abort", stop);\n',
    "",
  ],
  [
    "a limit for the whole call",
    U,
    "      moved();\n      onProgress",
    "      onProgress",
  ],
  [
    "no limit without movement",
    U,
    "    moved();\n    call.send",
    "    call.send",
  ],
  [
    "RECEIVING counts as arrived",
    U,
    ' &&\n    upload.readingState !== "RECEIVING"',
    "",
  ],
  [
    "login_required keeps the files",
    "src/app/startReactions.ts",
    "      dropPendingFiles();\n",
    "",
  ],
  [
    "the logout keeps the files",
    "src/app/logOut.ts",
    "  dropPendingFiles();\n",
    "",
  ],
  [
    "the logout of another tab keeps the files",
    "src/app/pageLockEvents.ts",
    "  dropPendingFiles();\n",
    "",
  ],
];
const TESTS = [
  "src/api/upload",
  "src/api/apiFetch",
  "src/session/pendingFiles",
  "src/app/logOut",
  "src/app/startReactions",
  "src/app/pageLockEvents",
];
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
