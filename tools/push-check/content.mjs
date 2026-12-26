// Looks at one file of an image: its name, its first bytes and its text.

import { gunzip, isGzip, isTar, isZip, readTar, readZip } from "./archives.mjs";

const MAX_DEPTH = 5;
const SECRET_FILE =
  /(^|[/!])(\.env(\.[^/!]+)?|\.netrc|\.pgpass|\.npmrc|\.git-credentials|\.dockercfg|\.docker\/config\.json|id_(rsa|dsa|ecdsa|ed25519)|[^/!]+\.(key|p12|pfx|jks|keystore)|secrets\/[^!]+)$/i;
const TEST_NAME = /(^|[/!])(TEST|CANARY)-/;
// The first bytes decide before the name, so a renamed document is found too.
const DOCUMENT = /^(255044462d|d0cf11e0)/;
const DOCUMENT_NAME = /\.(pdf|docx?|xlsx?|od[ts])$/i;
const PICTURE =
  /^(ffd8ff|89504e47|47494638|49492a00|4d4d002a|52494646.{8}57454250|.{8}66747970(6865|6d|61766966))/;
const PICTURE_NAME = /\.(jpe?g|png|hei[cf]|gif|tiff?|webp)$/i;
// xz, zstd, bzip2, 7z, lz4: no program here opens them.
const CLOSED = /^(fd377a585a00|28b52ffd|425a683[1-9]|377abcaf271c|04224d18)/;
// The second field of a user, by the name of the list in etc/. No list may hold a password, also not as a hash.
const NO_PASSWORD = {
  shadow: /^(!{1,2}\*?|\*)$/,
  passwd: /^(x|!{1,2}|\*)$/,
  // A group can have none.
  gshadow: /^(!{0,2}\*?)$/,
  group: /^(x|!{0,2}|\*)$/,
};
const USER_LIST = /(?:^|[/!])etc\/(g?shadow|passwd|group)-?$/;
// PAM keeps the old passwords here, so each row is one.
const OLD_PASSWORDS = /(?:^|[/!])etc\/security\/opasswd(\.old)?$/;
// The home of a person. CI builds in /home/runner.
const HOME =
  /\/(?:Users|home)\/(?!runner\/)[A-Za-z0-9._-]+\/|[A-Za-z]:(?:\\{1,2}|\/)Users(?:\\{1,2}|\/)[A-Za-z0-9._-]+/;

// A row of readable signs, and the same row with two bytes for each sign (UTF-16).
const ROW = /[\x20-\x7e\t]{8,}/g;
const WIDE_ROW = /[\x20-\x7e\t](?:\0[\x20-\x7e\t]){7,}/g;

/** The text after a mark for UTF-16. The search skips a file with a zero sign, so none stays. */
function markedText(bytes) {
  const start = bytes.subarray(0, 2).toString("hex");
  if (start !== "fffe" && start !== "feff") return "";
  const even = Buffer.from(bytes.subarray(0, bytes.length & ~1));
  if (start === "feff") even.swap16();
  return `${even.toString("utf16le").replaceAll("\0", "\n")}\n`;
}

/**
 * The text of a file. Of a program it is each row of 8 or more readable signs. A mark for UTF-16 can be
 * wrong, so the bytes behind it are read as a program too.
 */
export function textOf(bytes) {
  const marked = markedText(bytes);
  if (marked === "" && !bytes.includes(0)) return bytes.toString("utf8");
  let text = bytes.toString("latin1");
  // In a Java class two bytes with the length stand before a text, and they can look like a letter.
  if (bytes.length > 4 && bytes.readUInt32BE(0) === 0xcafebabe) {
    text = text.replaceAll(/\x01[\x00-\xff]{2}/g, "\n");
  }
  const wide = (text.match(WIDE_ROW) ?? []).map((row) =>
    row.replaceAll("\0", ""),
  );
  return `${marked}${[...(text.match(ROW) ?? []), ...wide].join("\n")}\n`;
}

function namesOf(path) {
  const rules = [];
  if (SECRET_FILE.test(path)) rules.push("secret-file");
  if (TEST_NAME.test(path)) rules.push("test-file");
  return rules;
}

function hasPassword(path, bytes) {
  if (OLD_PASSWORDS.test(path)) return bytes.toString("latin1").trim() !== "";
  const good = NO_PASSWORD[USER_LIST.exec(path)?.[1]];
  if (good === undefined) return false;
  return bytes
    .toString("latin1")
    .split("\n")
    .some((row) => row !== "" && !good.test(row.split(":")[1] ?? "?"));
}

function kindsOf(path, bytes) {
  if (hasPassword(path, bytes)) return ["password"];
  const first = bytes.subarray(0, 12).toString("hex");
  if (DOCUMENT.test(first) || DOCUMENT_NAME.test(path)) return ["document"];
  if (PICTURE.test(first) || PICTURE_NAME.test(path)) return ["picture"];
  if (CLOSED.test(first)) return ["closed-archive"];
  return [];
}

function innerFiles(path, bytes) {
  if (isGzip(bytes)) return [{ path: `${path}!`, bytes: gunzip(bytes) }];
  const entries = isZip(bytes)
    ? readZip(bytes)
    : isTar(bytes)
      ? readTar(bytes).filter(({ type }) => type === "0" || type === "7")
      : undefined;
  return entries?.map((entry) => ({
    path: `${path}!${entry.path}`,
    bytes: entry.bytes,
  }));
}

/**
 * Calls "name" with the name of each file, before anything opens it. Then "found" with each fault, and
 * "text" with the readable part. Both also get the bytes of the file that has it.
 *
 * @param {{path: string, bytes: Buffer}} file
 * @param {{name: Function, found: Function, text: Function, isTestDocument: Function}} visitor
 */
export function look(file, visitor, depth = 0) {
  const { path, bytes } = file;
  visitor.name(path);
  for (const rule of [...namesOf(path), ...kindsOf(path, bytes)])
    visitor.found(rule, path, bytes);
  if (bytes.length > 0 && visitor.isTestDocument(bytes))
    visitor.found("test-document", path, bytes);
  let inner;
  try {
    inner = innerFiles(path, bytes);
  } catch {
    visitor.found("closed-archive", path, bytes);
    return;
  }
  if (inner && depth === MAX_DEPTH) {
    visitor.found("closed-archive", path, bytes);
  } else if (inner) {
    for (const one of inner) look(one, visitor, depth + 1);
  } else {
    const text = textOf(bytes);
    if (HOME.test(text)) visitor.found("developer-path", path, bytes);
    visitor.text(text, path, bytes);
  }
}
