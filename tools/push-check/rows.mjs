// Reads ci/push-check.rows: the files that an image may have, and the known texts in foreign files.

const FORMS = {
  own: 4,
  foreign: 4,
  known: 6,
  fingerprint: 4,
};

// The lists of these packages hold a hash of each file, and image.mjs compares it.
const HAS_HASHES = /^(apk|deb|python):/;
const CONTENT = /^([0-9a-f]{64}|package)$/;

/** "*" is a part of a name, "**" also goes over folders. */
function pattern(text) {
  const parts = text.split(/(\*\*|\*)/).map((part) => {
    if (part === "**") return ".*";
    if (part === "*") return "[^/!]*";
    return part.replaceAll(/[\\^$.*+?()[\]{}|]/g, "\\$&");
  });
  // nosemgrep: javascript.lang.security.audit.detect-non-literal-regexp.detect-non-literal-regexp the text comes from our own list
  return new RegExp(`^${parts.join("")}$`, "s");
}

/**
 * @param {string} text the file
 * @returns {{files: object[], known: object[]}}
 */
export function readRows(text) {
  const rows = { files: [], known: [], fingerprints: [] };
  text.split(/\r?\n/).forEach((line, i) => {
    if (/^\s*(#|$)/.test(line)) return;
    const words = line.trim().split(/ {2,}/);
    const [kind] = words;
    if (words.length !== FORMS[kind] || words.some((word) => word === "")) {
      throw new Error(`line ${i + 1} of the rows is wrong`);
    }
    if (kind === "known") {
      const [, owner, rule, path, content] = words;
      if (
        !CONTENT.test(content) ||
        (content === "package" && !HAS_HASHES.test(owner))
      )
        throw new Error(`line ${i + 1} of the rows is wrong`);
      rows.known.push({
        content,
        rule,
        owner,
        path: pattern(path),
        text: `${owner}  ${rule}  ${path}`,
        used: false,
      });
    } else if (kind === "fingerprint") {
      const [, image, name] = words;
      if (!/^[A-Z_]+$/.test(name))
        throw new Error(`line ${i + 1} of the rows is wrong`);
      rows.fingerprints.push({ image, name });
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

/** Cuts the fingerprint of a public key out of the settings: exactly 40 signs behind the name of the row. */
export function withoutFingerprints(rows, image, text) {
  return rows.fingerprints
    .filter((row) => row.image === image)
    .reduce(
      (rest, { name }) =>
        rest.replaceAll(/\b([A-Z_]+)=[0-9A-F]{40}\b/g, (all, found) =>
          found === name ? `${name}=(fingerprint)` : all,
        ),
      text,
    );
}

/** A file with a test name is only good when a row writes exactly this path. */
export function isNamed(rows, image, path) {
  return rows.files.some((row) => row.image === image && row.text === path);
}

/**
 * A known text is only possible in a foreign file, in the package of the row and with the content of the
 * row: its SHA-256, or "package" when the list of the package has the hash of this file.
 */
export function isKnown(rows, finding) {
  if (finding.own) return false;
  const row = rows.known.find(
    (one) =>
      one.rule === finding.rule &&
      finding.packages.includes(one.owner) &&
      one.path.test(finding.path) &&
      (one.content === "package"
        ? finding.ofPackage === true
        : one.content === finding.hash),
  );
  if (row) row.used = true;
  return row !== undefined;
}
