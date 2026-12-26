// Makes small archives and images with TEST- content.

import crypto from "node:crypto";
import fs from "node:fs";
import path from "node:path";
import zlib from "node:zlib";

const sha256 = (bytes) =>
  crypto.createHash("sha256").update(bytes).digest("hex");

/** @param {{path: string, content?: string | Buffer, type?: string, link?: string}[]} files */
export function tar(files) {
  const blocks = files.map(
    ({ path: name, content = "", type = "0", link = "" }) => {
      const bytes = Buffer.from(content);
      const header = Buffer.alloc(512);
      header.write(name, 0);
      header.write("0000644\0", 100);
      header.write(`${bytes.length.toString(8).padStart(11, "0")}\0`, 124);
      header.write("        ", 148);
      header.write(type, 156);
      header.write(link, 157);
      header.write("ustar\0" + "00", 257);
      const sum = header.reduce((all, byte) => all + byte, 0);
      header.write(`${sum.toString(8).padStart(6, "0")}\0 `, 148);
      return Buffer.concat([
        header,
        bytes,
        Buffer.alloc((512 - (bytes.length % 512)) % 512),
      ]);
    },
  );
  return Buffer.concat([...blocks, Buffer.alloc(1024)]);
}

/** @param {Record<string, string | Buffer>} files */
export function zip(files) {
  const bodies = [];
  const list = [];
  let at = 0;
  for (const [name, content] of Object.entries(files)) {
    const bytes = Buffer.from(content);
    const packed = zlib.deflateRawSync(bytes);
    const local = Buffer.alloc(30);
    local.writeUInt32LE(0x04034b50, 0);
    local.writeUInt16LE(name.length, 26);
    const entry = Buffer.alloc(46);
    entry.writeUInt32LE(0x02014b50, 0);
    entry.writeUInt16LE(8, 10);
    entry.writeUInt32LE(packed.length, 20);
    entry.writeUInt32LE(bytes.length, 24);
    entry.writeUInt16LE(name.length, 28);
    entry.writeUInt32LE(at, 42);
    bodies.push(local, Buffer.from(name), packed);
    list.push(entry, Buffer.from(name));
    at += 30 + name.length + packed.length;
  }
  const end = Buffer.alloc(22);
  end.writeUInt32LE(0x06054b50, 0);
  end.writeUInt16LE(Object.keys(files).length, 10);
  end.writeUInt32LE(at, 16);
  return Buffer.concat([...bodies, ...list, end]);
}

/** Writes what "docker save" would write, already unpacked. */
export function save(folder, layers, config = {}) {
  fs.mkdirSync(folder, { recursive: true });
  layers.forEach((bytes, i) =>
    fs.writeFileSync(path.join(folder, `layer-${i}`), bytes),
  );
  const settings = {
    config,
    rootfs: { diff_ids: layers.map((bytes) => `sha256:${sha256(bytes)}`) },
  };
  fs.writeFileSync(path.join(folder, "settings"), JSON.stringify(settings));
  const manifest = [
    { Config: "settings", Layers: layers.map((_, i) => `layer-${i}`) },
  ];
  fs.writeFileSync(
    path.join(folder, "manifest.json"),
    JSON.stringify(manifest),
  );
}
