// Reads tar, gzip and zip files in memory. A part that it cannot read is an error, never "empty".

import zlib from "node:zlib";

const BLOCK = 512;
// No file of ours is near it. It stops a small archive that becomes endless.
const MAX_BYTES = 1_000_000_000;

const text = (bytes) => bytes.toString("utf8").replace(/\0.*$/s, "");

function number(bytes) {
  // GNU writes a large number in binary form.
  if (bytes[0] & 0x80) return Number(bytes.readBigUInt64BE(bytes.length - 8));
  const digits = text(bytes).trim();
  if (!/^[0-7]*$/.test(digits))
    throw new Error("a number in a tar header is wrong");
  return parseInt(digits || "0", 8);
}

function checkHeader(header) {
  let sum = 0;
  for (let i = 0; i < BLOCK; i++) sum += i >= 148 && i < 156 ? 32 : header[i];
  if (sum !== number(header.subarray(148, 156)))
    throw new Error("the check sum of a tar header is wrong");
}

/** The records "<length> <key>=<value>\n" of a pax header. */
function paxRecords(bytes) {
  const records = {};
  let at = 0;
  while (at < bytes.length) {
    const space = bytes.indexOf(0x20, at);
    const length = Number(bytes.toString("latin1", at, space));
    if (space < 0 || !(length > 0)) throw new Error("a pax header is wrong");
    const record = bytes.toString("utf8", space + 1, at + length - 1);
    const sign = record.indexOf("=");
    records[record.slice(0, sign)] = record.slice(sign + 1);
    at += length;
  }
  return records;
}

export function gunzip(bytes) {
  return zlib.gunzipSync(bytes, { maxOutputLength: MAX_BYTES });
}

export const isGzip = (bytes) => bytes[0] === 0x1f && bytes[1] === 0x8b;
export const isZip = (bytes) =>
  bytes.length > 3 && bytes.readUInt32LE(0) === 0x04034b50;
export const isTar = (bytes) =>
  bytes.length >= BLOCK && bytes.toString("latin1", 257, 262) === "ustar";

/**
 * All entries of a tar file.
 *
 * @returns {{path: string, type: string, link: string, owner: string, bytes: Buffer}[]}
 */
export function readTar(bytes) {
  const entries = [];
  let at = 0;
  let next = {};
  while (at + BLOCK <= bytes.length) {
    const header = bytes.subarray(at, at + BLOCK);
    if (header.every((byte) => byte === 0)) return entries;
    checkHeader(header);
    const type = String.fromCharCode(header[156] || 0x30);
    const size =
      next.size === undefined
        ? number(header.subarray(124, 136))
        : Number(next.size);
    const from = at + BLOCK;
    if (from + size > bytes.length)
      throw new Error("a tar file ends in the middle");
    const content = bytes.subarray(from, from + size);
    at = from + Math.ceil(size / BLOCK) * BLOCK;
    if (type === "x") next = { ...next, ...paxRecords(content) };
    else if (type === "L") next.path = text(content);
    else if (type === "K") next.linkpath = text(content);
    else if (type !== "g") {
      const folder =
        header.toString("latin1", 257, 263) === "ustar\0"
          ? text(header.subarray(345, 500))
          : "";
      const name = text(header.subarray(0, 100));
      entries.push({
        path: next.path ?? (folder ? `${folder}/${name}` : name),
        type,
        link: next.linkpath ?? text(header.subarray(157, 257)),
        owner: [
          text(header.subarray(265, 297)),
          text(header.subarray(297, 329)),
        ]
          .join(" ")
          .trim(),
        bytes: content,
      });
      next = {};
    }
  }
  throw new Error("a tar file has no end");
}

function endOfZip(bytes) {
  const last = Math.max(0, bytes.length - 22 - 65535);
  for (let at = bytes.length - 22; at >= last; at--) {
    if (bytes.readUInt32LE(at) === 0x06054b50) return at;
  }
  throw new Error("a zip file has no end");
}

/** All files of a zip file, also of a JAR or a wheel, by its list at the end. */
export function readZip(bytes) {
  const end = endOfZip(bytes);
  const count = bytes.readUInt16LE(end + 10);
  let at = bytes.readUInt32LE(end + 16);
  if (count === 0xffff || at === 0xffffffff)
    throw new Error("a zip file is too large");
  const entries = [];
  for (let i = 0; i < count; i++) {
    if (bytes.readUInt32LE(at) !== 0x02014b50)
      throw new Error("the list of a zip file is wrong");
    if (bytes.readUInt16LE(at + 8) & 1)
      throw new Error("a zip file has a password");
    const [name, extra, note] = [28, 30, 32].map((offset) =>
      bytes.readUInt16LE(at + offset),
    );
    const path = bytes.toString("utf8", at + 46, at + 46 + name);
    const local = bytes.readUInt32LE(at + 42);
    const from =
      local +
      30 +
      bytes.readUInt16LE(local + 26) +
      bytes.readUInt16LE(local + 28);
    const packed = bytes.subarray(from, from + bytes.readUInt32LE(at + 20));
    const method = bytes.readUInt16LE(at + 10);
    if (method !== 0 && method !== 8)
      throw new Error("a zip file has an unknown method");
    const content =
      method === 0
        ? packed
        : zlib.inflateRawSync(packed, { maxOutputLength: MAX_BYTES });
    if (content.length !== bytes.readUInt32LE(at + 24))
      throw new Error("a file in a zip file is not complete");
    if (!path.endsWith("/")) entries.push({ path, bytes: content });
    at += 46 + name + extra + note;
  }
  return entries;
}
