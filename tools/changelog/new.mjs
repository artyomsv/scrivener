// The command new: writes one valid fragment.

import fs from "node:fs";
import path from "node:path";
import { FOLDER, fragmentFolder, parseFragment } from "./fragments.mjs";
import { readWorkingName } from "./validate.mjs";

function content(type, text) {
  if (type === "none") return `${text}\n`;
  if (type === "internal") return `- ${text}\n`;
  return `---\nheadline: ${text}\nupgrade: none\n---\n`;
}

/**
 * Writes changelog.d/<type>-<slug>.md. The text is the headline, the point of an internal
 * fragment or the reason of a none fragment. It is required: a sample text would be valid too,
 * and then it could reach a release.
 */
export function newFragment(root, type, slug, text) {
  const file = `${type}-${slug}.md`;
  const bytes = Buffer.from(content(type, text));
  // The rule for the name permits no "/" and no "\", so the file stays in the folder.
  const { problems } = parseFragment(file, bytes, readWorkingName(root));
  if (problems.length > 0) {
    return { code: 1, lines: problems.map((problem) => `new: ${problem}`) };
  }
  const full = path.join(fragmentFolder(root), file);
  try {
    // "wx" writes only a new file and follows no link.
    fs.writeFileSync(full, bytes, { flag: "wx" });
  } catch (error) {
    if (error.code !== "EEXIST") throw error;
    return { code: 1, lines: [`${FOLDER}/${file}: the file exists`] };
  }
  const lines = [`made ${FOLDER}/${file}`];
  if (type !== "none") {
    lines.push("Does an operator have to do something? Then change upgrade.");
  }
  return { code: 0, lines };
}
