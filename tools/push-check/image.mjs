// Reads an image as "docker save" writes it: the settings, and each file of each layer.

import crypto from "node:crypto";
import fs from "node:fs";
import path from "node:path";
import { gunzip, isGzip, readTar } from "./archives.mjs";

const APK_LIST = /^(usr\/)?lib\/apk\/db\/installed$/;
const FILE_TYPES = ["0", "7", "1", "2"];
// Docker makes them for each container.
const MADE_BY_DOCKER =
  /^(\.dockerenv|dev\/.*|etc\/(hostname|hosts|resolv\.conf|mtab)|proc|sys)$/;

const hash = (kind, bytes, form = "hex") =>
  crypto.createHash(kind).update(bytes).digest(form);
const clean = (name) => name.replace(/^(\.?\/)+/, "").replace(/\/$/, "");

/** The files of the packages of Alpine with the hash of their content. */
export function packageFiles(text) {
  const files = new Map();
  let folder = "";
  let file = "";
  for (const row of text.split("\n")) {
    if (row.startsWith("F:")) folder = row.slice(2);
    if (row.startsWith("R:"))
      file = folder ? `${folder}/${row.slice(2)}` : row.slice(2);
    if (row.startsWith("Z:Q1")) files.set(file, row.slice(4));
  }
  return files;
}

function readLayer(folder, name, wanted) {
  let bytes = fs.readFileSync(path.join(folder, name));
  if (isGzip(bytes)) bytes = gunzip(bytes);
  // The settings of the image name the hash of each layer, so a layer that is cut is found here.
  if (`sha256:${hash("sha256", bytes)}` !== wanted)
    throw new Error("a layer is not the one of the image");
  return readTar(bytes).map((entry) => ({ ...entry, path: clean(entry.path) }));
}

/**
 * @param {string} folder the content of the file that "docker save" wrote
 * @returns {{settings: object, layers: object[][], isOfPackage: Function}}
 */
export function readImage(folder) {
  const [manifest, ...more] = JSON.parse(
    fs.readFileSync(path.join(folder, "manifest.json"), "utf8"),
  );
  if (!manifest || more.length > 0)
    throw new Error("the file does not hold exactly one image");
  const settings = JSON.parse(
    fs.readFileSync(path.join(folder, manifest.Config), "utf8"),
  );
  const wanted = settings.rootfs?.diff_ids ?? [];
  if (wanted.length === 0) throw new Error("the image has no layer");
  if (manifest.Layers.length !== wanted.length)
    throw new Error("a layer of the image is missing");
  const layers = manifest.Layers.map((name, i) =>
    readLayer(folder, name, wanted[i]),
  );
  const lists = layers
    .flat()
    .filter((entry) => APK_LIST.test(entry.path))
    .map((entry) => packageFiles(entry.bytes.toString("utf8")));
  const isOfPackage = (entry) => {
    const hashes = lists.map((list) => list.get(entry.path)).filter(Boolean);
    return (
      hashes.length > 0 && hashes.includes(hash("sha1", entry.bytes, "base64"))
    );
  };
  return { settings, layers, isOfPackage };
}

/**
 * Another program lists the files of the finished image. Each of them must be in a layer that was read.
 *
 * @param {object[][]} layers
 * @param {string} list one path per line, from "docker export" and "tar"
 */
export function missingFiles(layers, list) {
  const read = new Set(
    layers
      .flat()
      .flatMap((entry) =>
        FILE_TYPES.includes(entry.type) ? [entry.path] : [],
      ),
  );
  const files = list
    .split("\n")
    .filter((name) => name !== "" && !name.endsWith("/"))
    .map(clean)
    .filter((name) => !MADE_BY_DOCKER.test(name));
  if (files.length === 0) throw new Error("the finished image has no file");
  return files.filter((name) => !read.has(name));
}
