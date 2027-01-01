import fs from "node:fs";
const faults = {
  "other-login-open": ["ui/src/app/lockAsTold.ts", "!isOtherLogin(user, loginMark)", "(!isInSetUp || !isOtherLogin(user, loginMark))", "isInSetUp || "],
  "other-login-setup": ["ui/src/app/lockAsTold.ts", "!isOtherLogin(user, loginMark)", "(isInSetUp || !isOtherLogin(user, loginMark))"],
  "mark-of-now": ["ui/src/app/lockAsTold.ts", "running?.loginMark ?? before?.loginMark", "before?.loginMark"],
  "activity-same-person": ["ui/src/app/askIfLocked.ts", "user !== undefined && isOtherLogin(user, mark)", "user !== undefined && isOtherLogin(user, undefined)"],
  "activity-tells-nobody": ["ui/src/app/askIfLocked.ts", "if (isOther) tellTabs(\"locked\");", "if (isOther && mark === undefined) tellTabs(\"locked\");"],
  "missing-mark-is-other": ["ui/src/app/vaultQuestion.ts", "mark !== undefined && loginMark !== undefined && loginMark !== mark", "loginMark !== mark || mark === undefined"],
  "two-buttons": ["ui/src/features/documents/FileRow.tsx", "<Button kind=\"quiet\" size=\"small\"", "<Button key={String(state === \"SENT\")} kind=\"quiet\" size=\"small\""],
};
// The first one means: only the open vault forgets the person, the set-up does not.
faults["other-login-open"] = ["ui/src/app/lockAsTold.ts", "!isOtherLogin(user, loginMark)", "(!isInSetUp || !isOtherLogin(user, loginMark))"];
const name = process.argv[2];
if (name === undefined) console.log(Object.keys(faults).join("\n"));
else {
  const [file, from, to] = faults[name];
  const text = fs.readFileSync(file, "utf8");
  if (text.split(from).length !== 2) throw new Error(`${name}: not once in ${file}`);
  fs.writeFileSync(file, text.replace(from, () => to));
}
