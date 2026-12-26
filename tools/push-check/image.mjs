// Reads an image as "docker save" writes it: the settings, and each file of each layer.

import crypto from "node:crypto";
import fs from "node:fs";
import path from "node:path";
import { gunzip, isGzip, readTar } from "./archives.mjs";

const APK_LIST = /^(usr\/)?lib\/apk\/db\/installed$/;
const DEB_SUMS = /^var\/lib\/dpkg\/info\/[^/]+\.md5sums$/;
const PYTHON_LIST = /\/site-packages\/([^/]+)\.dist-info\/RECORD$/;
const DEB_STATUS = "var/lib/dpkg/status";
const PACKAGE_LISTS = /(^|\/)lib\/(apk|dpkg)\/|\.dist-info\/RECORD$/;
// Our numbers in deploy/images.lock decide about these two foreign images.
const IMAGE_VERSIONS = {
  PYTHON_VERSION: "image:python-",
  JAVA_VERSION: "image:java-",
};
const FILE_TYPES = ["0", "7", "1", "2"];
// Docker makes them for each container.
const MADE_BY_DOCKER =
  /^(\.dockerenv|dev\/.*|etc\/(hostname|hosts|resolv\.conf|mtab)|proc|sys)$/;

const hash = (kind, bytes, form = "hex") =>
  crypto.createHash(kind).update(bytes).digest(form);
const clean = (name) => name.replace(/^(\.?\/)+/, "").replace(/\/$/, "");

/** The files of the packages of Alpine: the name of the package and the hash of the content. */
export function packageFiles(text) {
  const files = new Map();
  let owner = "";
  let folder = "";
  let file = "";
  for (const row of text.split("\n")) {
    if (row.startsWith("P:")) owner = `apk:${row.slice(2)}`;
    if (row.startsWith("F:")) folder = row.slice(2);
    if (row.startsWith("R:"))
      file = folder ? `${folder}/${row.slice(2)}` : row.slice(2);
    if (row.startsWith("Z:Q1")) files.set(file, { owner, hash: row.slice(4) });
  }
  return files;
}

/** The same for one list of Debian. */
export function debianFiles(name, text) {
  const files = new Map();
  if (DEB_SUMS.test(name)) {
    const owner = `deb:${path.posix.basename(name, ".md5sums").replace(/:.*/, "")}`;
    for (const [, hash, file] of text.matchAll(/^([0-9a-f]{32}) {2}(.+)$/gm)) {
      files.set(file, { owner, hash });
    }
  } else if (name === DEB_STATUS) {
    // The settings files of the packages. A third word says that the file is not used now.
    let owner = "";
    for (const row of text.split("\n")) {
      if (row.startsWith("Package: ")) owner = `deb:${row.slice(9)}`;
      const [, file, hash] = /^ \/(\S+) ([0-9a-f]{32})$/.exec(row) ?? [];
      if (file) files.set(file, { owner, hash });
    }
  }
  return files;
}

/** The same for one package of Python. RECORD stands beside it. A compiled file has no hash there. */
export function pythonFiles(name, text) {
  const files = new Map();
  const [, owner] = PYTHON_LIST.exec(name) ?? [];
  if (!owner) return files;
  const folder = path.posix.dirname(path.posix.dirname(name));
  for (const [, file, hash] of text.matchAll(
    /^([^",\n]+),(?:sha256=([\w-]+))?,\d*\r?$/gm,
  )) {
    files.set(path.posix.join(folder, file), {
      owner: `python:${owner}`,
      hash: hash && Buffer.from(hash, "base64url").toString("base64"),
    });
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
 * @returns {{settings: object, layers: object[][], isOfPackage: Function, packagesOf: Function}}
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
  const versions = (settings.config?.Env ?? []).flatMap((row) => {
    const [name, value] = row.split("=");
    return Object.hasOwn(IMAGE_VERSIONS, name)
      ? [IMAGE_VERSIONS[name] + value]
      : [];
  });
  const foundIn = (entry) => {
    // Debian lists some files as "lib/..." and stores them as "usr/lib/...".
    const names = [entry.path, entry.path.replace(/^usr\//, "")];
    return lists.flatMap(({ kind, form, files }) =>
      names
        .filter((name) => files.has(name))
        .map((name) => ({ kind, form, ...files.get(name) })),
    );
  };
  const isOfPackage = (entry) =>
    foundIn(entry).some(
      (one) => one.hash === hash(one.kind, entry.bytes, one.form),
    );
  // A JAR has its version in its name. A file of no package belongs to the foreign image.
  const packagesOf = (entry) => {
    if (entry.path.endsWith(".jar"))
      return [`jar:${path.posix.basename(entry.path, ".jar")}`];
    const owners = foundIn(entry).map(({ owner }) => owner);
    return owners.length > 0 ? [...new Set(owners)] : versions;
  };
  return { settings, layers, isOfPackage, packagesOf };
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
