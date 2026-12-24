// The two files that a release writes: releases.json and CHANGELOG.md (part 11, section 8.3).
//
// Copied from artyomsv/code-spire, tools/changelog/changelog.mjs,
// commit 22b0dfa77e39fe1c65f00084e720c78c9e7f0bab, and changed.

import fs from "node:fs";
import path from "node:path";
import { CannotCheck, UPGRADES, USER_TYPES } from "./fragments.mjs";
import { readReleases, RELEASES } from "./versions.mjs";

export const CHANGELOG = "CHANGELOG.md";
const START = `# Changelog

Written by \`tools/changelog\`. Nobody changes this file by hand.
`;
const INTERNAL = "### Internal";

const headingOf = ({ version, date }) => `## ${version} - ${date}`;
const titleOf = (type) => `### ${type[0].toUpperCase()}${type.slice(1)}`;
const upgradeLine = (upgrade) => `Upgrade: ${upgrade.join(", ")}`;

function entryLine({ headline, refs }) {
  const end = refs.length > 0 ? ` (${refs.join(", ")})` : "";
  return `- **${headline}**${end}`;
}

/** The lines at the start of a section: what an operator must know before the update. */
function operatorLines({ upgrade, wayBack, wayBackReason }) {
  const lines = [upgradeLine(upgrade)];
  if (wayBack) lines.push(`Way back: ${wayBack}. ${wayBackReason}`);
  return lines;
}

/** The values of all fragments together, in a fixed order. */
export function joinUpgrades(fragments) {
  const all = new Set(fragments.flatMap(({ upgrade }) => upgrade));
  const joined = UPGRADES.filter((value) => value !== "none" && all.has(value));
  return joined.length > 0 ? joined : ["none"];
}

/** The entry of releases.json for these fragments. */
export function makeRelease(version, date, fragments, { wayBack, reason }) {
  const entries = USER_TYPES.flatMap((type) =>
    fragments
      .filter((fragment) => fragment.type === type)
      .map(({ headline, refs }) => ({ type, headline, refs })),
  );
  const chosen = wayBack ? { wayBack, wayBackReason: reason } : {};
  const upgrade = joinUpgrades(fragments);
  return { version, date, upgrade, ...chosen, entries };
}

/** The text of one fragment as points of a list. */
function points(fragment) {
  const { type, refs, body } = fragment;
  if (type === "internal") {
    return refs.length > 0 ? [body, `  Refs: ${refs.join(", ")}`] : [body];
  }
  const lines = body === "" ? [] : body.split("\n");
  // Under its headline. So only lines that come from releases.json start at the first column.
  const indented = lines.map((line) => (line.trim() ? `  ${line}` : ""));
  return [entryLine(fragment), ...indented];
}

function renderSection(release, fragments) {
  const lines = [headingOf(release)];
  for (const line of operatorLines(release)) lines.push("", line);
  for (const type of [...USER_TYPES, "internal"]) {
    const own = fragments.filter((fragment) => fragment.type === type);
    if (own.length === 0) continue;
    lines.push("", titleOf(type), "", ...own.flatMap(points));
  }
  return `${lines.join("\n")}\n`;
}

/** The text of the late fragments (part 11, section 10.1), or nothing. */
export function renderLate(late) {
  const told = late.filter(({ type }) => type !== "none");
  if (told.length === 0) return [];
  return [
    "",
    "### Also in this release",
    "",
    "These changes came in after the changelog was written. The next section lists them again.",
    "",
    upgradeLine(joinUpgrades(told)),
    "",
    ...told.flatMap(points),
  ];
}

/** CHANGELOG.md with a new section at the top. */
export function addSection(text, release, fragments) {
  const at = text.search(/^## /m);
  const before = at < 0 ? text : text.slice(0, at);
  const after = at < 0 ? "" : `\n${text.slice(at)}`;
  return `${before.trimEnd()}\n\n${renderSection(release, fragments)}${after}`;
}

/** The section of a version without its heading, or null. */
export function findSection(text, release) {
  const lines = text.split("\n");
  const start = lines.indexOf(headingOf(release));
  if (start < 0) return null;
  const length = lines
    .slice(start + 1)
    .findIndex((line) => line.startsWith("## "));
  const end = length < 0 ? lines.length : start + 1 + length;
  return lines
    .slice(start + 1, end)
    .join("\n")
    .trim();
}

/** Whether both files name the same versions with the same dates, in the same order. */
export function sameVersions({ text, releases }) {
  const headings = text.split("\n").filter((line) => line.startsWith("## "));
  return headings.join("\n") === releases.map(headingOf).join("\n");
}

/** Whether the section says exactly what the entry in releases.json says. */
export function sameContent(text, release) {
  const wanted = operatorLines(release);
  let type = null;
  for (const entry of release.entries) {
    if (entry.type !== type) wanted.push(titleOf(entry.type));
    type = entry.type;
    wanted.push(entryLine(entry));
  }
  const lines = findSection(text, release).split("\n");
  const internal = lines.indexOf(INTERNAL);
  const found = lines
    .slice(0, internal < 0 ? lines.length : internal)
    .filter((line) => /^\S/.test(line));
  return found.join("\n") === wanted.join("\n");
}

function hasForm({ date, upgrade, entries }) {
  return (
    typeof date === "string" &&
    Array.isArray(upgrade) &&
    Array.isArray(entries) &&
    entries.every(
      ({ type, headline, refs }) =>
        USER_TYPES.includes(type) &&
        typeof headline === "string" &&
        Array.isArray(refs),
    )
  );
}

/** Both files. Before the first release there is none of them. */
export function readRecord(root) {
  const releases = readReleases(root);
  if (!releases.every(hasForm)) {
    throw new CannotCheck(`${RELEASES} does not have the form of section 8.3`);
  }
  const full = path.join(root, CHANGELOG);
  const text = fs.existsSync(full) ? fs.readFileSync(full, "utf8") : START;
  return { releases, text: text.replaceAll("\r\n", "\n") };
}

export function writeRecord(root, { releases, text }) {
  const json = `${JSON.stringify({ releases }, null, 2)}\n`;
  fs.writeFileSync(path.join(root, RELEASES), json);
  fs.writeFileSync(path.join(root, CHANGELOG), text);
}
