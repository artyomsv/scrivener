// Reads an image as "docker save" writes it: the settings, and each file of each layer.

import crypto from "node:crypto";
import fs from "node:fs";
import path from "node:path";
import { gunzip, isGzip, readTar } from "./archives.mjs";

const APK_LIST = /^(usr\/)?lib\/apk\/db\/installed$/;
const DEB_SUMS = /^var\/lib\/dpkg\/info\/[^/]+\.md5sums$/;
const PYTHON_LIST = /\/site-packages\/[^/]+\.dist-info\/RECORD$/;
const DEB_STATUS = "var/lib/dpkg/status";
const PACKAGE_LISTS = /(^|\/)lib\/(apk|dpkg)\/|\.dist-info\/RECORD$/;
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

/** The files of the packages of Debian with the hash of their content. It names a package, it proves nothing. */
export function debianFiles(name, text) {
  const files = new Map();
  if (DEB_SUMS.test(name)) {
    for (const [, hash, file] of text.matchAll(/^([0-9a-f]{32}) {2}(.+)$/gm))
      files.set(file, hash);
  } else if (name === DEB_STATUS) {
    // The settings files of the packages. A third word says that the file is not used now.
    for (const [, file, hash] of text.matchAll(/^ \/(\S+) ([0-9a-f]{32})$/gm))
      files.set(file, hash);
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

/** The files of the packages of Python with the hash of their content. RECORD stands beside the package. */
export function pythonFiles(name, text) {
  const files = new Map();
  if (!PYTHON_LIST.test(name)) return files;
  const folder = path.posix.dirname(path.posix.dirname(name));
  for (const [, file, hash] of text.matchAll(
    /^([^",\n]+),sha256=([\w-]+),\d+\r?$/gm,
  )) {
    files.set(
      path.posix.join(folder, file),
      Buffer.from(hash, "base64url").toString("base64"),
    );
  }
  return files;
}

function listsOf(entries, kind, form, read) {
  return entries
    .filter((entry) => PACKAGE_LISTS.test(entry.path) && entry.bytes.length > 0)
    .map((entry) => ({
      kind,
      form,
      files: read(entry.path, entry.bytes.toString("utf8")),
    }))
    .filter(({ files }) => files?.size > 0);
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
  const entries = layers.flat();
  const lists = [
    ...listsOf(entries, "sha1", "base64", (name, text) =>
      APK_LIST.test(name) ? packageFiles(text) : undefined,
    ),
    ...listsOf(entries, "md5", "hex", debianFiles),
    ...listsOf(entries, "sha256", "base64", pythonFiles),
  ];
  const isOfPackage = (entry) => {
    // Debian lists some files as "lib/..." and stores them as "usr/lib/...".
    const names = [entry.path, entry.path.replace(/^usr\//, "")];
    return lists.some(({ kind, form, files }) => {
      const wanted = names.map((name) => files.get(name)).filter(Boolean);
      return (
        wanted.length > 0 && wanted.includes(hash(kind, entry.bytes, form))
      );
    });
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
