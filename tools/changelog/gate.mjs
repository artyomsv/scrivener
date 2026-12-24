// The command gate (part 11, section 8.4): a changed product file needs a new fragment, and the
// fragment must fit the change.
//
// Copied from artyomsv/code-spire, tools/changelog/changelog.mjs,
// commit 22b0dfa77e39fe1c65f00084e720c78c9e7f0bab, and changed.

import { FOLDER, parseFragment } from "./fragments.mjs";
import { addedFragments, readBytes, readChanges, startOf } from "./changes.mjs";
import { lossyMigrations, neededUpgrades } from "./required.mjs";
import { problemLines, readWorkingName } from "./validate.mjs";

/** Files that need no fragment. Everything else needs one, also a new folder. The only list. */
export const NOT_COUNTED = [
  /^docs\//,
  /^design\//,
  /^ci\//,
  /^tools\//,
  /^\.github\//,
  /^changelog\.d\//,
  /^releases\.json$/,
  /^[^/]+\.md$/, // also CHANGELOG.md
  /^arch\//,
  /^e2e\//,
  /^stack-tests\//,
  /^fake-ai\//,
  /^testdata\//,
  /(?:^|\/)src\/test\//,
  /^ui\/.*\.test\.tsx?$/,
];
// No person can have a name with brackets.
const DEPENDABOT = "dependabot[bot]";
const SHOWN = 10;

export function isCounted(file) {
  return !NOT_COUNTED.some((pattern) => pattern.test(file));
}

/** The start of a long list. A name can hold a line break, which could be a command for GitHub. */
function shown(names) {
  const lines = names
    .slice(0, SHOWN)
    .map((name) => `  - ${name.replace(/\p{Cc}/gu, "?")}`);
  if (names.length > SHOWN) lines.push(`  and ${names.length - SHOWN} more`);
  return lines;
}

function readAdded(root, start, head) {
  const workingName = readWorkingName(root);
  return addedFragments(root, start, head).map((file) =>
    parseFragment(
      file,
      readBytes(root, head, `${FOLDER}/${file}`),
      workingName,
    ),
  );
}

/** Part 11, section 11.6: an operator must know that the way back needs the backup. */
function namesRestore({ upgrade, body }) {
  return upgrade?.includes("migration") && /\brestore\b/i.test(body);
}

/**
 * Compares two commits. Returns the exit code, 0 or 1, and the lines to print. Throws CannotCheck.
 *
 * @param {string} base a full commit ID, or only zeros: then every file counts as new
 * @param {string} head a full commit ID
 * @param {string} [author] the GitHub name of the author of the pull request
 */
export function gate(root, base, head, author) {
  if (author === DEPENDABOT) {
    return { code: 0, lines: ["Dependabot needs no fragment"] };
  }
  const start = startOf(root, base, head);
  const changes = readChanges(root, start, head);
  const counted = changes.map((change) => change.path).filter(isCounted);
  const added = readAdded(root, start, head);
  const lines = problemLines(added);
  if (counted.length > 0 && added.length === 0) {
    lines.push(
      "These files need a new changelog fragment, and there is none:",
      ...shown(counted),
      "Make one: node tools/changelog/changelog.mjs new <type> <slug> <text>",
      `The types are in ${FOLDER}/README.md. Nothing to say? Use none and give the reason.`,
    );
  }
  const upgrades = added.flatMap((fragment) => fragment.upgrade ?? []);
  const needed = neededUpgrades(root, start, head, changes, isCounted);
  for (const [value, names] of Object.entries(needed)) {
    if (names.length === 0 || upgrades.includes(value)) continue;
    lines.push(
      `A new fragment must have "upgrade: ${value}" because of:`,
      ...shown(names),
    );
  }
  const lossy = lossyMigrations(root, head, changes, isCounted);
  if (lossy.length > 0 && !added.some(namesRestore)) {
    lines.push(
      'A new fragment with "upgrade: migration" must say in its body that the way back is a restore, because of:',
      ...shown(lossy),
    );
  }
  if (lines.length > 0) return { code: 1, lines };
  return {
    code: 0,
    lines: [
      `${counted.length} files that count, ${added.length} new fragments`,
    ],
  };
}
