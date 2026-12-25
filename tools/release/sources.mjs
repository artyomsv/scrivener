// What a commit says about itself: Flyway files, formats, packs, images and the values of the chart.
//
// Everything comes from the commit, not from the folder. So the last release is read in the same
// way as this one. A source that is not where this file looks for it stops the writer: an empty
// answer would be a wrong number in a signed file.

import { listFiles, parts, readBytes, search } from "../changelog/changes.mjs";
import { git } from "../changelog/programs.mjs";
import { requiredValues } from "../changelog/required.mjs";

const MIGRATIONS = "vault-service/src/main/resources/db/migration/";
const CONTRACT = "job-contract/src/main/resources/contract/";
const SAMPLES = "testdata/formats/";
const BACKUP = "deploy/ops/backup";
const BAKE = "deploy/images/docker-bake.hcl";
const LOCK = "deploy/images.lock";
const STACKS = ["deploy/local/", "deploy/helm/"];

/** An input or a source is wrong, so there is no release.json. "lines" holds each reason. */
export class Refused extends Error {
  constructor(...lines) {
    super(lines.join("\n"));
    this.lines = lines;
  }
}

const readText = (root, commit, file) =>
  readBytes(root, commit, file).toString("utf8");

const newest = (numbers) => Math.max(0, ...numbers);

/** The Flyway files: number to name and content ID. */
function readMigrations(root, commit) {
  const files = new Map();
  const args = ["ls-tree", "-r", "-z", commit, "--", MIGRATIONS];
  for (const entry of parts(git(root, args))) {
    const [about, file] = entry.split("\t");
    const name = file.slice(MIGRATIONS.length);
    const number = Number(/^V([1-9][0-9]*)__[a-z0-9_]+\.sql$/.exec(name)?.[1]);
    if (!number) throw new Refused(`${file}: the name of a Flyway file`);
    if (files.has(number)) throw new Refused(`${file}: a number used twice`);
    files.set(number, `${about.split(" ")[2]} ${name}`);
  }
  if (files.size === 0) throw new Refused(`${MIGRATIONS}: no Flyway file`);
  return files;
}

/**
 * The field "database", and whether anything changed since the last release. Until a migration can
 * say more (part 11, section 11.6, rule 3), only an app of the newest schema starts on it.
 */
export function readDatabase(root, previous, commit) {
  const before = previous === null ? new Map() : readMigrations(root, previous);
  const after = readMigrations(root, commit);
  const rewritten = [...before].some(([key, file]) => after.get(key) !== file);
  const added = [...after.keys()].filter((number) => !before.has(number));
  const schemaBefore = newest(before.keys());
  const schemaAfter = newest(after.keys());
  if (!rewritten && added.some((number) => number < schemaBefore)) {
    throw new Refused(`${MIGRATIONS}: a new file is older than the last one`);
  }
  return {
    changed: rewritten || added.length > 0,
    database: {
      schemaBefore,
      schemaAfter,
      oldestAppSchema: schemaAfter,
      emptyDatabaseOnly: rewritten,
    },
  };
}

const formatOf = (number) => ({ writes: number, reads: number });

function readJobContract(root, commit) {
  const numbers = listFiles(root, commit, [CONTRACT]).map((file) =>
    Number(/^v([1-9][0-9]*)\//.exec(file.slice(CONTRACT.length))?.[1] ?? 0),
  );
  if (newest(numbers) === 0) throw new Refused(`${CONTRACT}: no version`);
  return newest(numbers);
}

/** The samples of the locked records: "<record type>/v<n>.bin". */
export function readSamples(root, commit) {
  const files = listFiles(root, commit, [SAMPLES]);
  if (files.length === 0) throw new Refused(`${SAMPLES}: the folder is gone`);
  return files.filter((file) => file.endsWith(".bin"));
}

function readLockedRecord(root, commit) {
  return newest(
    readSamples(root, commit).map((file) => {
      const name = file.slice(SAMPLES.length);
      const match = /^[a-z][a-z0-9_-]*\/v([1-9][0-9]*)\.bin$/.exec(name);
      if (!match) throw new Refused(`${file}: the name of a format sample`);
      return Number(match[1]);
    }),
  );
}

function readBackup(root, commit) {
  const scripts = listFiles(root, commit, ["deploy/ops/"]).filter((file) =>
    file.startsWith(BACKUP),
  );
  if (scripts.length === 0) return 0;
  const numbers = scripts.flatMap((file) => [
    ...readText(root, commit, file).matchAll(/^backup_format=([1-9][0-9]*)$/gm),
  ]);
  if (numbers.length !== 1) {
    throw new Refused(`${BACKUP}*: not one line backup_format=<number>`);
  }
  return Number(numbers[0][1]);
}

export function readFormats(root, commit) {
  return {
    lockedRecord: formatOf(readLockedRecord(root, commit)),
    backup: formatOf(readBackup(root, commit)),
    jobContract: formatOf(readJobContract(root, commit)),
  };
}

/** ID and version of each pack, from the one place in its module that makes its PackInfo. */
export function readPacks(root, commit) {
  const modules = parts(git(root, ["ls-tree", "-z", "--name-only", commit]))
    .filter((name) => name.startsWith("pack-") && name !== "pack-api")
    .sort();
  return modules.map((module) => {
    const found = listFiles(root, commit, [`${module}/src/main/java/`])
      .filter((file) => file.endsWith(".java"))
      .flatMap((file) => [
        ...readText(root, commit, file).matchAll(
          /\bnew PackInfo\(\s*"([^"]*)",\s*"([^"]*)"/g,
        ),
      ]);
    if (found.length !== 1) {
      throw new Refused(`${module}: not one PackInfo with its ID and version`);
    }
    return { id: found[0][1], version: found[0][2] };
  });
}

/** The names of our images. T-ARC-15 compares this list with README 3.3. */
export function readImageNames(root, commit) {
  const group = /^group "default" \{\s*targets\s*=\s*\[([^\]]*)\]/m.exec(
    readText(root, commit, BAKE),
  );
  const names = [...(group?.[1] ?? "").matchAll(/"([^"]+)"/g)];
  if (names.length === 0) throw new Refused(`${BAKE}: no group "default"`);
  return names.map((match) => match[1]);
}

/** The rows of images.lock that our stacks start. The others only build or check something. */
export function readForeignImages(root, commit) {
  const used = new Set(
    search(root, commit, "sha256:[0-9a-f]{64}")
      .filter((found) => STACKS.some((place) => found.path.startsWith(place)))
      .map((found) => found.text),
  );
  const rows = readText(root, commit, LOCK)
    .split("\n")
    .filter((line) => line.trim() !== "" && !line.startsWith("#"))
    .map((line) => {
      const [name, , image = ""] = line.trim().split(/\s+/);
      const [repository, digest] = image.split("@");
      return { name, repository, digest };
    });
  const images = rows.filter(({ digest }) => used.has(digest));
  const known = new Set(images.map(({ digest }) => digest));
  if ([...used].some((digest) => !known.has(digest))) {
    throw new Refused(`${LOCK}: a stack uses an image that has no row`);
  }
  if (images.length === 0) throw new Refused(`${LOCK}: no stack uses an image`);
  return images;
}

/** Names of required values of the chart that the last release did not require. */
export function readNewSettings(root, previous, commit) {
  const before = previous === null ? [] : [...requiredValues(root, previous)];
  const names = [...requiredValues(root, commit)]
    .filter((name) => !before.includes(name))
    .map((name) =>
      name
        .slice(name.indexOf(": ") + 2)
        .split("/")
        .filter((part) => part !== "properties")
        .join("."),
    )
    .sort();
  const isSecret = (name) => name.split(".")[0] === "secrets";
  return {
    newRequiredValues: names.filter((name) => !isSecret(name)),
    newRequiredSecrets: names.filter(isSecret),
  };
}
