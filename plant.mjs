// Three planted faults that do not hide each other.
import fs from "node:fs";
const file = "ui/src/features/documents/useDeletion.ts";
let text = fs.readFileSync(file, "utf8");
function put(old, next) {
  if (text.split(old).length !== 2) throw new Error(`Not once: ${old}`);
  text = text.replace(old, () => next);
}
// A: nobody asks for the open period after the wait. C: after "Back" there is no toast.
put(
  "if (openPeriod().number !== number) return;",
  "if (openPeriod().number === number && !isThere.current) return;",
);
// B: the row of the upload panel goes only after the wait.
put("    request.onDeleted?.();\n", "");
put("    onGone();\n  }\n\n  /** Reads", "    request.onDeleted?.();\n    onGone();\n  }\n\n  /** Reads");
fs.writeFileSync(file, text);
