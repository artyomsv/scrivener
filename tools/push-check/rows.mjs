// Reads ci/push-check.rows: the files that an image may have, and the known texts in foreign files.

const FORMS = {
  own: 3,
  foreign: 3,
  known: 4,
};

/** "*" is a part of a name, "**" also goes over folders. */
function pattern(text) {
  const parts = text.split(/(\*\*|\*)/).map((part) => {
    if (part === "**") return ".*";
    if (part === "*") return "[^/!]*";
    return part.replaceAll(/[\\^$.*+?()[\]{}|]/g, "\\$&");
  });
  return new RegExp(`^${parts.join("")}$`, "s");
}

/**
 * @param {string} text the file
 * @returns {{files: object[], known: object[]}}
 */
export function readRows(text) {
  const rows = { files: [], known: [] };
  text.split(/\r?\n/).forEach((line, i) => {
    if (/^\s*(#|$)/.test(line)) return;
    const words = line.trim().split(/ {2,}/);
    const [kind] = words;
    if (words.length !== FORMS[kind] || words.some((word) => word === "")) {
      throw new Error(`line ${i + 1} of the rows is wrong`);
    }
    if (kind === "known") {
      const [, rule, path, reason] = words;
      rows.known.push({
        rule,
        path: pattern(path),
        text: `${rule}  ${path}`,
        reason,
        used: false,
      });
    } else {
      const [, image, path] = words;
      rows.files.push({ kind, image, path: pattern(path), text: path });
    }
  });
  if (rows.files.length === 0) throw new Error("the rows permit no file");
  return rows;
}

/** "own", "foreign" or nothing for a file that no row permits. */
export function kindOf(rows, image, path) {
  return rows.files.find(
    (row) => (row.image === "*" || row.image === image) && row.path.test(path),
  )?.kind;
}

/** A file with a test name is only good when a row writes exactly this path. */
export function isNamed(rows, image, path) {
  return rows.files.some((row) => row.image === image && row.text === path);
}

/** A known text is only possible in a foreign file. */
export function isKnown(rows, finding) {
  if (finding.own) return false;
  const row = rows.known.find(
    (one) => one.rule === finding.rule && one.path.test(finding.path),
  );
  if (row) row.used = true;
  return row !== undefined;
}
