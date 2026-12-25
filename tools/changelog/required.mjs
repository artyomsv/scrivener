// Which values of "upgrade" a change needs (part 11, section 8.4).

import path from "node:path";
import { CannotCheck } from "./fragments.mjs";
import { listFiles, readBytes, search } from "./changes.mjs";
import { classify } from "../migrations/classes.mjs";

const SCHEMA = "deploy/helm/docvault/values.schema.json";
const MIGRATION = /(?:^|\/)db\/migration\//;
const FORMATS = "testdata/formats/";
const COMPOSE_FILE = /^compose.*\.ya?ml$/;
// The last character is no dot, so the end of a sentence is not a part of the name.
const MOUNTED = "/run/secrets/[A-Za-z0-9_.-]*[A-Za-z0-9]";

function addRequired(node, place, names) {
  if (node === null || typeof node !== "object") return;
  // "required" can also be the name of a value. Then it is no list.
  if (Array.isArray(node.required)) {
    for (const name of node.required) names.add(`${SCHEMA}: ${place}${name}`);
  }
  for (const [key, child] of Object.entries(node)) {
    addRequired(child, `${place}${key}/`, names);
  }
}

/** Each required value of the chart: the file, then its place in the schema. */
export function requiredValues(root, commit) {
  const names = new Set();
  if (listFiles(root, commit, [SCHEMA]).length === 0) return names;
  let schema;
  try {
    schema = JSON.parse(readBytes(root, commit, SCHEMA).toString("utf8"));
  } catch (error) {
    if (error instanceof CannotCheck) throw error;
    throw new CannotCheck(`${SCHEMA} is not JSON`);
  }
  addRequired(schema, "", names);
  return names;
}

/** The names in the list "secrets" at the top level. It reads the layout that Prettier writes. */
export function composeSecrets(text) {
  const names = [];
  let inside = false;
  for (const line of text.split(/\r?\n/)) {
    if (/^[^\s#]/.test(line)) inside = line.startsWith("secrets:");
    const match = inside && /^ {2}["']?([A-Za-z0-9_.-]+)["']?:/.exec(line);
    if (match) names.push(match[1]);
  }
  return names;
}

function secretNames(root, commit, isCounted) {
  const names = new Set();
  for (const { path: file, text } of search(root, commit, MOUNTED)) {
    if (isCounted(file)) names.add(`secret ${path.posix.basename(text)}`);
  }
  for (const file of listFiles(root, commit, ["deploy/"])) {
    if (!COMPOSE_FILE.test(path.posix.basename(file))) continue;
    const text = readBytes(root, commit, file).toString("utf8");
    for (const name of composeSecrets(text)) names.add(`secret ${name}`);
  }
  return names;
}

function newNames(read, start, head) {
  const before = start === null ? new Set() : read(start);
  return [...read(head)].filter((name) => !before.has(name));
}

/** Each value of "upgrade" that this change needs, with the files or names that need it. */
export function neededUpgrades(root, start, head, changes, isCounted) {
  const files = (test) => changes.filter(test).map((change) => change.path);
  return {
    migration: files(
      ({ path: file }) => MIGRATION.test(file) && isCounted(file),
    ),
    config: [
      ...newNames((commit) => requiredValues(root, commit), start, head),
      ...newNames(
        (commit) => secretNames(root, commit, isCounted),
        start,
        head,
      ),
    ],
    format: files(
      ({ status, path: file }) =>
        status === "A" && file.startsWith(FORMATS) && !file.endsWith(".md"),
    ),
  };
}

/** Each changed Flyway file after which an older version may not work (part 11, section 11.6). */
export function lossyMigrations(root, head, changes, isCounted) {
  return changes
    .filter(({ status, path: file }) => status !== "D" && MIGRATION.test(file))
    .map((change) => change.path)
    .filter(isCounted)
    .filter((file) => {
      const text = readBytes(root, head, file).toString("utf8");
      return classify(text).reasons.length > 0;
    });
}
