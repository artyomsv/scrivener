// The commands release, check-release and section (part 11, sections 8.3, 8.5 and 10.1).
//
// Copied from artyomsv/code-spire, tools/changelog/changelog.mjs,
// commit 22b0dfa77e39fe1c65f00084e720c78c9e7f0bab, and changed.

import fs from "node:fs";
import path from "node:path";
import { FOLDER, parseFragment, readFolder } from "./fragments.mjs";
import {
  addSection,
  CHANGELOG,
  findSection,
  makeRelease,
  readRecord,
  renderLate,
  sameContent,
  sameVersions,
  writeRecord,
} from "./record.mjs";
import {
  fragmentProblems,
  problemLines,
  readWorkingName,
} from "./validate.mjs";
import {
  compareVersions,
  nextVersion,
  parseVersion,
  RELEASES,
} from "./versions.mjs";

// "previous-images" is the weakest class (part 11, section 11.6), so nobody can choose it.
const STRICTER = ["restore", "forward-only"];
const NOT_THE_SAME = `${CHANGELOG} and ${RELEASES} do not name the same versions and dates`;

const refused = (lines) => ({ code: 1, lines });

function versionProblem(version, fragments, releases) {
  const wanted = parseVersion(version);
  if (!wanted) return ["the version does not have the form X.Y.Z"];
  const used = releases.map((release) => release.version);
  if (used.includes(version)) return [`the version ${version} is used`];
  const smallest = nextVersion(fragments, used);
  if (compareVersions(wanted, parseVersion(smallest)) >= 0) return [];
  return [
    `the version ${version} is too small, the smallest one is ${smallest}`,
  ];
}

/** The reason is public like a fragment, so it has the rules of a none fragment. */
function wayBackProblems(root, workingName, { wayBack, reason }) {
  if (wayBack === undefined) return [];
  const lines = [];
  if (!STRICTER.includes(wayBack)) {
    lines.push(
      `--way-back permits only a stricter class: ${STRICTER.join(", ")}`,
    );
  }
  const file = "none-reason.md";
  const text = parseFragment(file, Buffer.from(reason), workingName);
  for (const line of fragmentProblems(root, [text])) {
    lines.push(line.replace(`${FOLDER}/${file}`, "--reason"));
  }
  return lines;
}

/**
 * Writes both files and deletes the fragments. It looks at everything before it writes anything.
 * "choice" holds wayBack and reason, or nothing. Returns the exit code and the lines to print.
 */
export function release(root, version, choice = {}) {
  const workingName = readWorkingName(root);
  const fragments = readFolder(root, workingName);
  const wrong = fragmentProblems(root, fragments);
  if (wrong.length > 0) return refused(wrong);
  const record = readRecord(root);
  const lines = [
    ...versionProblem(version, fragments, record.releases),
    ...wayBackProblems(root, workingName, choice),
  ];
  if (!sameVersions(record)) lines.push(NOT_THE_SAME);
  if (lines.length > 0) return refused(lines);

  const { wayBack, reason } = choice;
  const today = new Date().toISOString().slice(0, 10);
  const entry = makeRelease(version, today, fragments, {
    wayBack,
    reason: reason?.trim(),
  });
  writeRecord(root, {
    releases: [entry, ...record.releases],
    text: addSection(record.text, entry, fragments),
  });
  for (const { file } of fragments) fs.rmSync(path.join(root, FOLDER, file));
  const count = `${fragments.length} fragments`;
  return {
    code: 0,
    lines: [`${version} is in ${CHANGELOG} and ${RELEASES}, with ${count}`],
  };
}

/**
 * Whether this version is the newest one in both files, and both say the same. A fragment that is
 * still there came too late. That is no fault: the commit cannot change any more.
 */
export function checkRelease(root, version) {
  const record = readRecord(root);
  const newest = record.releases[0];
  const lines = [];
  if (newest?.version !== version) {
    lines.push(`the newest version in ${RELEASES} is another one`);
  }
  if (!sameVersions(record)) lines.push(NOT_THE_SAME);
  else if (newest && !sameContent(record.text, newest)) {
    lines.push(`${CHANGELOG} and ${RELEASES} do not say the same`);
  }
  const late = readFolder(root, readWorkingName(root));
  lines.push(...problemLines(late));
  if (lines.length > 0) return refused(lines);
  return {
    code: 0,
    lines: [
      `${version} is the newest version, and both files agree`,
      ...late.map(({ file, upgrade }) => {
        const place = `${FOLDER}/${file}`;
        return `${place}: too late for this changelog, upgrade: ${upgrade.join(", ")}`;
      }),
    ],
  };
}

/** The text for the GitHub release: the section, and for the newest version the late fragments. */
export function section(root, version) {
  const { releases, text } = readRecord(root);
  const entry = releases.find((release) => release.version === version);
  const found = entry ? findSection(text, entry) : null;
  if (found === null) return refused([`${CHANGELOG} has no such version`]);
  if (entry !== releases[0]) return { code: 0, lines: [found] };
  const late = readFolder(root, readWorkingName(root));
  const wrong = problemLines(late);
  if (wrong.length > 0) return refused(wrong);
  return { code: 0, lines: [found, ...renderLate(late)] };
}
