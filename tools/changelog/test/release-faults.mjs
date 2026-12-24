// The planted faults of the release commands and of the hook for faults.test.mjs: test, right
// text, wrong text, file.

const HOOK = "../../ci/hooks/pre-commit";

export const RELEASE_FAULTS = {
  release: [
    [
      "the whole way of two releases",
      "for (const { file } of fragments) fs.rmSync",
      "for (const { file } of []) fs.rmSync",
    ],
    [
      "the whole way of two releases",
      "[entry, ...record.releases]",
      "[...record.releases, entry]",
    ],
    [
      "the whole way of two releases",
      "text.search(/^## /m)",
      "-1",
      "record.mjs",
    ],
    [
      "releases.json has the form of the specification",
      "joinUpgrades(fragments);",
      'joinUpgrades(fragments.filter(({ type }) => type !== "internal"));',
      "record.mjs",
    ],
    [
      "CHANGELOG.md has one section per version",
      '[...USER_TYPES, "internal"]',
      "USER_TYPES",
      "record.mjs",
    ],
    [
      "a release without a fragment is possible",
      'joined.length > 0 ? joined : ["none"]',
      "joined",
      "record.mjs",
    ],
    [
      "a wrong fragment leaves all files unchanged",
      "if (wrong.length > 0) return refused(wrong);",
      "",
    ],
    [
      "a fragment with private data leaves all files unchanged",
      "const wrong = fragmentProblems(root, fragments);",
      "const wrong = problemLines(fragments);",
    ],
    ["a used version is refused", "used.includes(version)", "false"],
    [
      "a step that is too small is refused, a larger one is not",
      "parseVersion(smallest)) >= 0",
      "parseVersion(used[0] ?? '0.0.0')) >= 0",
    ],
    [
      "a step that is too small is refused, a larger one is not",
      "parseVersion(smallest)) >= 0",
      "parseVersion(smallest)) === 0",
    ],
    [
      "a person may choose a stricter way back",
      "wayBackReason: reason }",
      "}",
      "record.mjs",
    ],
    ["a weaker class is refused", "!STRICTER.includes(wayBack)", "false"],
    [
      "the reason has the rules of a fragment",
      "of fragmentProblems(root, [text])",
      "of problemLines([text])",
    ],
    [
      "a late fragment is named and is in the section",
      "...late.map(",
      "...[].map(",
    ],
    [
      "a late fragment is named and is in the section",
      "[found, ...renderLate(late)]",
      "[found]",
    ],
    [
      "a late fragment is named and is in the section",
      "if (entry !== releases[0])",
      "if (false)",
    ],
    [
      "only a none fragment that is late adds nothing to the section",
      "told.length === 0",
      "false",
      "record.mjs",
    ],
    [
      "a wrong late fragment is refused",
      "lines.push(...problemLines(late));",
      "",
    ],
    [
      "check-release refuses another version",
      "newest?.version !== version",
      "false",
    ],
    [
      "two files that name other versions are refused",
      "releases.map(headingOf)",
      "headings",
      "record.mjs",
    ],
    [
      "two files that say something else are refused",
      "!sameContent(record.text, newest)",
      "false",
    ],
    [
      "a file that cannot be read is not a green check",
      "!releases.every(hasForm)",
      "false",
      "record.mjs",
    ],
  ],
  hook: [
    [
      "the hook stops a wrong fragment",
      'changelog.mjs" validate --staged || code=1',
      'changelog.mjs" validate --staged || true',
      HOOK,
    ],
    [
      "the hook reads the staged file and not the one in the folder",
      "validate --staged",
      "validate",
      HOOK,
    ],
    [
      "the hook reads the index of commit --all",
      "process.env.GIT_INDEX_FILE",
      "null",
      "staged.mjs",
    ],
    [
      "the hook refuses a link and a sub-folder",
      '!NORMAL_FILE.test(mode) || file.includes("/")',
      "false",
      "staged.mjs",
    ],
    [
      "the hook does not look at fragments when none changed",
      "git diff --cached --quiet -- changelog.d",
      "false",
      HOOK,
    ],
    [
      "the hook finds private data in a fragment",
      '"$ci/secret-scan.sh" --staged || code=1',
      ":",
      HOOK,
    ],
  ],
};
