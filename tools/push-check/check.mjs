#!/usr/bin/env node
// The two halves of ci/push-check.sh. It searches the texts for secrets between them.
//
//   node tools/push-check/check.mjs read <folder> <image>...   reads <folder>/<image>/ and writes the
//                                                              texts to <folder>/scan-<number>/
//   node tools/push-check/check.mjs report <folder>            adds what the search found, and decides
//
// Exit code 0: good. 1: a finding. 2: the check did not run or is not complete.

import crypto from "node:crypto";
import fs from "node:fs";
import path from "node:path";
import { execFileSync } from "node:child_process";
import { fileURLToPath } from "node:url";
import { look } from "./content.mjs";
import { missingFiles, readImage } from "./image.mjs";
import {
  isKnown,
  isNamed,
  kindOf,
  readRows,
  withoutFingerprints,
} from "./rows.mjs";

const ROWS = "ci/push-check.rows";
export const SCANS = 4;
const NAMES = "(names)";
const SECRET_NAME =
  /password|passwd|secret|token|credential|api_?key|private_?key/i;
// Each search must find it, or the search did not work. Joined here, because our own search reads this file.
const PLANTED = ["756", "0000", "0000", "00"].join(".");
const FOUND = /^FOUND (\S+) "(\d+|planted)\.txt" line (\d+)/;
const SEARCHED = /^secret-scan: found a value in the staged changes\./m;

const hashOf = (bytes) =>
  crypto.createHash("sha256").update(bytes).digest("hex");

/** The hashes of the files below testdata/ in the commit HEAD. */
function testDocuments() {
  const git = (...words) => execFileSync("git", words, { maxBuffer: 1e9 });
  const ids = git(
    "ls-tree",
    "-r",
    "--format=%(objectname)",
    "HEAD",
    "testdata/",
  )
    .toString()
    .split("\n");
  const hashes = new Set(
    ids.filter(Boolean).map((id) => hashOf(git("cat-file", "blob", id))),
  );
  if (hashes.size === 0)
    throw new Error("testdata/ has no file in the commit HEAD");
  return hashes;
}

/** Gives each different text one number and spreads them over the folders of the searches. */
class Texts {
  constructor(folder) {
    this.folders = Array.from({ length: SCANS }, (_, i) =>
      path.join(folder, `scan-${i}`),
    );
    this.sizes = this.folders.map(() => 0);
    this.numbers = new Map();
    this.places = [];
    for (const one of this.folders) {
      fs.mkdirSync(one);
      fs.writeFileSync(path.join(one, "planted.txt"), `${PLANTED}\n`);
    }
  }

  add(text, place) {
    const hash = hashOf(text);
    let number = this.numbers.get(hash);
    if (number === undefined) {
      number = this.places.length;
      this.numbers.set(hash, number);
      this.places.push([]);
      const smallest = this.sizes.indexOf(Math.min(...this.sizes));
      this.sizes[smallest] += text.length;
      fs.writeFileSync(
        path.join(this.folders[smallest], `${number}.txt`),
        text,
      );
    }
    this.places[number].push(place);
  }
}

/** The parts of the settings. The history also shows what the base image did. */
export function settingsOf({ config = {}, history = [], ...rest }) {
  const { Env = [], Labels = {}, ...others } = config;
  return [
    ["(variables)", Env],
    ["(labels)", Labels],
    ["(history)", history],
    ["(other settings)", { ...rest, ...others }],
  ].map(([place, value]) => ({ place, text: JSON.stringify(value, null, 1) }));
}

/** Names of variables and labels with a value that looks secret by its name. */
export function secretNames({ config = {} }) {
  const variables = (config.Env ?? []).map((row) => [
    row.replace(/=.*/s, ""),
    row.replace(/^[^=]*=/, ""),
  ]);
  return [
    ...variables.map((pair) => ["(variables)", ...pair]),
    ...Object.entries(config.Labels ?? {}).map((pair) => ["(labels)", ...pair]),
  ]
    .filter(([, name, value]) => value !== "" && SECRET_NAME.test(name))
    .filter(([, name]) => !/_file$/i.test(name))
    .map(([place, name]) => `${place} ${name}`);
}

/** Looks at the files of all layers, and gives the names of these files and of those inside. */
export function readFiles(
  { layers, isOfPackage, packagesOf },
  { image, rows, texts, documents, add },
) {
  const names = [];
  let files = 0;
  for (const [i, entry] of layers.flatMap((layer, i) =>
    layer.map((one) => [i + 1, one]),
  )) {
    names.push({
      path: entry.path,
      row: `/${entry.path}\t${entry.link}\t${entry.owner}`,
    });
    if (entry.type !== "0" && entry.type !== "7") continue;
    files++;
    // The mark that a file of a layer below is deleted. That layer is read too.
    const isMark = path.posix.basename(entry.path).startsWith(".wh.");
    if (isMark && entry.bytes.length === 0) continue;
    const ofPackage = isOfPackage(entry);
    const kind = ofPackage ? "foreign" : kindOf(rows, image, entry.path);
    const own = kind !== "foreign";
    const packages = own ? [] : packagesOf(entry);
    // What a "known" row asks. The hash is the one of the file inside of an archive.
    const about = (bytes) =>
      own ? { own } : { own, packages, ofPackage, hash: hashOf(bytes) };
    if (kind === undefined) add("not-permitted", entry.path, { own });
    look(entry, {
      // Before the file is opened: a finding prints this name, so the search must know it.
      name: (name) => {
        if (name !== entry.path) names.push({ path: name, row: name });
      },
      found: (rule, name, bytes) => {
        // The programmer of a foreign file can have a home (part 11, section 9.6, rule 2).
        if (rule === "developer-path" && !own) return;
        if (rule === "test-file" && isNamed(rows, image, name)) return;
        add(rule, name, about(bytes));
      },
      text: (text, name, bytes) =>
        texts.add(text, { image, layer: i, path: name, ...about(bytes) }),
      isTestDocument: (bytes) => documents.has(hashOf(bytes)),
    });
  }
  if (files === 0) throw new Error(`${image}: no layer has a file`);
  console.log(`${image}: read ${layers.length} layers with ${files} files`);
  return names;
}

function readOne(folder, image, rows, texts, documents) {
  const findings = [];
  const add = (rule, name, about) =>
    findings.push({ image, rule, path: name, ...about });
  const content = readImage(path.join(folder, image, "saved"));
  const list = fs.readFileSync(path.join(folder, image, "files"), "utf8");
  const missing = missingFiles(content.layers, list).length;
  if (missing > 0) {
    throw new Error(
      `${image}: ${missing} files of the image are in no layer that was read`,
    );
  }
  const names = readFiles(content, { image, rows, texts, documents, add });
  for (const name of secretNames(content.settings))
    add("secret-name", name, { own: true });
  // One row for each name, so the row of a finding says which name holds a secret.
  const rowsOfNames = names
    .map(({ row }) => row.replaceAll(/[\0-\x08\x0a-\x1f]/g, " "))
    .join("\n");
  const visitor = {
    name: () => {},
    found: (rule, name) => add(rule, name, { own: true }),
    text: (text, name) =>
      texts.add(text, { image, layer: 0, path: name, own: true }),
    isTestDocument: () => false,
  };
  for (const { place, text } of [
    ...settingsOf(content.settings).map(({ place, text }) => ({
      place,
      text: withoutFingerprints(rows, image, text),
    })),
    { place: NAMES, text: rowsOfNames },
  ]) {
    look({ path: place, bytes: Buffer.from(text) }, visitor);
  }
  return { findings, names: names.map((name) => name.path) };
}

function read(folder, images) {
  const rows = readRows(fs.readFileSync(ROWS, "utf8"));
  const texts = new Texts(folder);
  const documents = testDocuments();
  const results = images.map((image) =>
    readOne(folder, image, rows, texts, documents),
  );
  const state = {
    images,
    findings: results.flatMap(({ findings }) => findings),
    names: Object.fromEntries(
      images.map((image, i) => [image, results[i].names]),
    ),
    places: texts.places,
  };
  fs.writeFileSync(path.join(folder, "state.json"), JSON.stringify(state));
  return 0;
}

/** The findings of one search. Without the planted value the search did not work. */
export function readSearch(log, places) {
  const rows = log.split("\n").flatMap((line) => {
    const match = FOUND.exec(line);
    if (line.startsWith("FOUND") && !match) {
      throw new Error("a finding of the search cannot be read");
    }
    return match
      ? [{ rule: match[1], number: match[2], line: Number(match[3]) }]
      : [];
  });
  if (!SEARCHED.test(log) || !rows.some(({ number }) => number === "planted")) {
    throw new Error("a search for secrets did not find its planted value");
  }
  return rows
    .filter(({ number }) => number !== "planted")
    .flatMap(({ rule, number, line }) =>
      places[Number(number)].map((place) => ({ ...place, rule, line })),
    );
}

/** One line for each finding. A name that holds a secret itself is not printed. */
export function linesOf(findings, names) {
  const secret = findings
    .filter((finding) => finding.path === NAMES && finding.line)
    .map(({ image, line }) => ({ image, name: names[image][line - 1] }));
  const isSecret = (image, name) =>
    secret.some(
      (one) =>
        one.image === image &&
        (name === one.name || name.startsWith(`${one.name}!`)),
    );
  const lines = findings.map(({ image, rule, layer, path: name }) => {
    const shown = isSecret(image, name) ? "(a name with a secret)" : name;
    const place = JSON.stringify(shown.startsWith("(") ? shown : `/${shown}`);
    return `RED  ${image}: ${rule} in ${place}${layer ? `, layer ${layer}` : ""}`;
  });
  return [...new Set(lines)];
}

function report(folder) {
  const rows = readRows(fs.readFileSync(ROWS, "utf8"));
  const state = JSON.parse(
    fs.readFileSync(path.join(folder, "state.json"), "utf8"),
  );
  const searches = Array.from({ length: SCANS }, (_, i) =>
    readSearch(
      fs.readFileSync(path.join(folder, `scan-${i}.log`), "utf8"),
      state.places,
    ),
  );
  const findings = [...state.findings, ...searches.flat()];
  const lines = linesOf(
    findings.filter((finding) => !isKnown(rows, finding)),
    state.names,
  );
  for (const line of lines) console.log(line);
  for (const row of rows.known.filter((one) => !one.used)) {
    console.log(`not needed now: known  ${row.text}`);
  }
  console.log(
    `push-check: ${state.images.length} images, ${lines.length} findings`,
  );
  return lines.length > 0 ? 1 : 0;
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  try {
    const [command, folder, ...images] = process.argv.slice(2);
    if (command === "read" && images.length > 0)
      process.exitCode = read(folder, images);
    else if (command === "report" && images.length === 0)
      process.exitCode = report(folder);
    else throw new Error("wrong words, see the head of this file");
  } catch (error) {
    console.error(`push-check: ${error.message}`);
    process.exitCode = 2;
  }
}
