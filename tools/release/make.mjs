// Puts release.json together (part 11, section 11.2). Nobody writes a value by hand.

import { createHash } from "node:crypto";
import fs from "node:fs";
import path from "node:path";
import { CannotCheck, readFolder } from "../changelog/fragments.mjs";
import { git, run } from "../changelog/programs.mjs";
import { joinUpgrades, readRecord } from "../changelog/record.mjs";
import { checkRelease } from "../changelog/release.mjs";
import { readWorkingName } from "../changelog/validate.mjs";
import { findProblems } from "./schema.mjs";
import {
  readDatabase,
  readForeignImages,
  readFormats,
  readImageNames,
  readNewSettings,
  readPacks,
  Refused,
} from "./sources.mjs";

const SCHEMA = "deploy/release/release-v1.schema.json";
const REGISTRY = "ghcr.io/artyomsv/docvault";
const ID = /^[0-9a-f]{64}$/;
// Plainly made up. Nothing has this hash.
const NO_HASH = "0".repeat(64);
// Part 11, section 4.4. One that is missing was not run.
const CHECKS = ["scan", "imageRules", "stack", "browser"];
// From weak to strict (part 11, section 11.6).
const CLASSES = ["previous-images", "restore", "forward-only"];

function readJson(file) {
  let bytes;
  try {
    bytes = fs.readFileSync(file, "utf8");
  } catch {
    throw new CannotCheck("a file of the command line cannot be read");
  }
  try {
    return JSON.parse(bytes);
  } catch {
    throw new Refused(`${path.basename(file)} is not JSON`);
  }
}

/** Each problem of a file that says it is a release.json. */
export function checkFile(root, file) {
  return findProblems(readJson(path.join(root, SCHEMA)), readJson(file));
}

/** The commit in the folder. All sources are read from it, so nothing may differ from it. */
function readCommit(root) {
  const args = ["status", "--porcelain", "--untracked-files=all"];
  if (git(root, args) !== "") {
    throw new Refused("the folder holds files that are not committed");
  }
  return git(root, ["rev-parse", "HEAD"]).trim();
}

function commitOfRelease(root, version) {
  const tag = `refs/tags/v${version}^{commit}`;
  const args = ["rev-parse", "--verify", "--quiet", tag];
  const result = run(root, "git", args);
  if (result.status !== 0) {
    throw new CannotCheck("the tag of the last release is not in this clone");
  }
  return result.stdout.trim();
}

/** The entry of this version, joined with the late fragments (part 11, section 10.1). */
function readRelease(root, version) {
  const { code, lines } = checkRelease(root, version);
  if (code !== 0) throw new Refused(...lines);
  const [entry, last] = readRecord(root).releases;
  const late = readFolder(root, readWorkingName(root));
  return {
    kinds: joinUpgrades([entry, ...late]),
    chosen: entry.wayBack ?? CLASSES[0],
    from: last?.version ?? "0.0.0",
    previous: last ? commitOfRelease(root, last.version) : null,
  };
}

const sameNames = (a, b) =>
  [...a].sort().join("\n") === [...b].sort().join("\n");

/** What candidate.json says (part 11, section 4.4). */
function readCandidate(root, file, names, commit) {
  const candidate = readJson(file) ?? {};
  const { candidateVersion, commit: built, run: id, ...rest } = candidate;
  if (candidateVersion !== 1) throw new Refused("an unknown candidateVersion");
  if (!ID.test(built)) throw new Refused("the candidate has no full commit ID");
  if (!Number.isSafeInteger(id) || id < 1) {
    throw new Refused("the candidate has no run");
  }
  const checks = rest.checks ?? {};
  const all = [...CHECKS, ...Object.keys(checks)];
  if (all.some((name) => checks[name] !== "passed")) {
    throw new Refused("a check of the candidate has not passed");
  }
  const images = Array.isArray(rest.images) ? rest.images : [];
  if (
    !sameNames(
      images.map((image) => image?.name),
      names,
    )
  ) {
    throw new Refused("the candidate has not exactly the images of the build");
  }
  const args = ["merge-base", "--is-ancestor", built, commit];
  if (run(root, "git", args).status !== 0) {
    throw new Refused("the commit of the candidate is not in this release");
  }
  const digests = new Map(images.map(({ name, digest }) => [name, digest]));
  return { commit: built, run: id, digests };
}

/** The field "images", and the commit and the run that made them. */
function readImages(root, file, commit) {
  const names = readImageNames(root, commit);
  const candidate = file
    ? readCandidate(root, file, names, commit)
    : { commit, run: 0, digests: null };
  const { digests } = candidate;
  const images = names.map((name) => ({
    name,
    repository: `${REGISTRY}/${name}`,
    digest: digests ? digests.get(name) : `sha256:${NO_HASH}`,
    sbom: `${name}.cdx.json`,
  }));
  return { images, imageCommit: candidate.commit, candidateRun: candidate.run };
}

/** Name and hash of every file of the release, but release.json and its signature. */
function readFiles(folder, names) {
  if (folder === undefined) {
    return names.map((name) => ({ name, sha256: NO_HASH }));
  }
  let found;
  try {
    found = fs.readdirSync(folder);
  } catch {
    throw new CannotCheck("the folder with the release files cannot be read");
  }
  if (!sameNames(found, names)) {
    throw new Refused(
      `the release has exactly these files: ${names.join(", ")}`,
    );
  }
  return names.map((name) => {
    const bytes = fs.readFileSync(path.join(folder, name));
    return { name, sha256: createHash("sha256").update(bytes).digest("hex") };
  });
}

/** The formats as one list. A locked record has the name of its type. */
const listFormats = ({ lockedRecords, ...others }) => [
  ...lockedRecords,
  ...Object.entries(others).map(([type, one]) => ({
    type: `.${type}`,
    ...one,
  })),
];

/** Whether the last release cannot read something that this one writes (section 11.6). */
function hasNewFormat(root, previous, formats) {
  if (previous === null) return false;
  const old = listFormats(readFormats(root, previous));
  return listFormats(formats).some(
    ({ type, writes }) =>
      writes > (old.find((one) => one.type === type)?.reads ?? 0),
  );
}

function readUpgrade(root, release, commit, lossy, formats) {
  const { from, kinds, chosen, previous } = release;
  const restore = lossy || hasNewFormat(root, previous, formats);
  const calculated = restore ? "restore" : "previous-images";
  const strictest = Math.max(
    ...[calculated, chosen].map((name) => CLASSES.indexOf(name)),
  );
  return {
    from,
    kinds,
    wayBack: CLASSES[strictest],
    ...readNewSettings(root, previous, commit),
  };
}

function toText(root, manifest) {
  const problems = findProblems(readJson(path.join(root, SCHEMA)), manifest);
  if (problems.length > 0) throw new Refused(...problems);
  return `${JSON.stringify(manifest, null, 2)}\n`;
}

/**
 * The text of release.json. "inputs" holds candidate, fullRun and files. One that is missing gives
 * zeros, and the program permits this only for a dry run.
 */
export function makeRelease(root, version, inputs, now) {
  const commit = readCommit(root);
  const release = readRelease(root, version);
  const { lossy, database } = readDatabase(root, release.previous, commit);
  const formats = readFormats(root, commit);
  const { images, imageCommit, candidateRun } = readImages(
    root,
    inputs.candidate,
    commit,
  );
  const chart = `docvault-${version}.tgz`;
  const files = readFiles(
    inputs.files,
    [chart, "smoke.sh", ...images.map(({ sbom }) => sbom)].sort(),
  );
  const { sha256 } = files.find(({ name }) => name === chart);
  return toText(root, {
    manifestVersion: 1,
    product: "docvault",
    version,
    commit,
    imageCommit,
    createdAt: now.toISOString().replace(/\.\d+Z$/, "Z"),
    platform: "linux/amd64",
    images,
    foreignImages: readForeignImages(root, commit),
    chart: { file: chart, version, sha256 },
    files,
    database,
    formats,
    packs: readPacks(root, commit),
    upgrade: readUpgrade(root, release, commit, lossy, formats),
    proof: { candidateRun, fullRun: inputs.fullRun ?? 0 },
  });
}
