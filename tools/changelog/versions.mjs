// The version rules (part 11, section 8.5) and the command next.
//
// Copied from artyomsv/code-spire, tools/changelog/changelog.mjs,
// commit 22b0dfa77e39fe1c65f00084e720c78c9e7f0bab, and changed.

import fs from "node:fs";
import path from "node:path";
import { CannotCheck, readFolder } from "./fragments.mjs";
import { problemLines, readWorkingName } from "./validate.mjs";

export const RELEASES = "releases.json";
const NUMBER = "(0|[1-9][0-9]*)";
const VERSION = new RegExp(`^${NUMBER}\\.${NUMBER}\\.${NUMBER}$`);
const NEW_N = ["added", "changed", "deprecated", "removed"];

/** The three numbers of "X.Y.Z", or null. */
export function parseVersion(text) {
  const match = VERSION.exec(text);
  return match && match.slice(1).map(Number);
}

/** Below 0, 0 or above 0, for two results of parseVersion. */
export function compareVersions(a, b) {
  return a[0] - b[0] || a[1] - b[1] || a[2] - b[2];
}

/**
 * The smallest permitted version. Without a fragment P grows: updates of Dependabot need no
 * fragment, and they need a release too.
 *
 * @param {{type: string, upgrade: string[]}[]} fragments valid ones
 * @param {string[]} used all versions in releases.json
 */
export function nextVersion(fragments, used) {
  const newest = used.map(parseVersion).sort(compareVersions).at(-1);
  const [x, n, p] = newest ?? [0, 0, 0];
  const growsN = fragments.some(
    ({ type, upgrade }) =>
      NEW_N.includes(type) || upgrade.some((value) => value !== "none"),
  );
  return growsN ? `${x}.${n + 1}.0` : `${x}.${n}.${p + 1}`;
}

/** The list in releases.json. Before the first release there is no such file. */
export function readReleases(root) {
  const full = path.join(root, RELEASES);
  if (!fs.existsSync(full)) return [];
  let releases;
  let versions;
  try {
    ({ releases } = JSON.parse(fs.readFileSync(full, "utf8")));
    versions = releases.map((release) => release.version);
  } catch {
    throw new CannotCheck(`${RELEASES} does not have the form of section 8.3`);
  }
  if (!versions.every((version) => parseVersion(version))) {
    throw new CannotCheck(`${RELEASES} holds a version that is not X.Y.Z`);
  }
  return releases;
}

export function next(root) {
  const fragments = readFolder(root, readWorkingName(root));
  const lines = problemLines(fragments);
  if (lines.length > 0) return { code: 1, lines };
  const used = readReleases(root).map((release) => release.version);
  return { code: 0, lines: [nextVersion(fragments, used)] };
}
