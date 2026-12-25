// The planted faults of the gate for faults.test.mjs: test, right text, wrong text, file.

export const GATE_FAULTS = {
  gate: [
    [
      "each entry of the list has a file that does not count",
      "  /^stack-tests\\//,\n",
      "",
    ],
    ["everything else counts", "/^[^/]+\\.md$/", "/\\.md$/"],
    [
      "product code needs a new fragment",
      "counted.length > 0 && added.length === 0",
      "false",
    ],
    [
      "a Markdown file inside a module needs a fragment",
      "/^[^/]+\\.md$/",
      "/\\.md$/",
    ],
    [
      "a deleted and a moved file need a fragment",
      'renames = "--no-renames"',
      'renames = "--find-renames"',
      "changes.mjs",
    ],
    ["only documents need no fragment", "  /^docs\\//,\n", ""],
    [
      "an old fragment is not a new one",
      'status === "A"',
      'status !== "D"',
      "changes.mjs",
    ],
    [
      "an old fragment is not a new one",
      '"--find-renames"',
      '"--no-renames"',
      "changes.mjs",
    ],
    [
      "another file in changelog.d is not a fragment",
      "path.posix.dirname(file) === FOLDER",
      "true",
      "changes.mjs",
    ],
    ["a new fragment must be valid", "problemLines(added)", "[]"],
    [
      "later work on master does not count",
      'return git(root, ["merge-base", base, head]).trim();',
      "return base;",
      "changes.mjs",
    ],
    [
      "the files come from the commits and not from the folder",
      'head, "--find-renames"',
      '"HEAD", "--find-renames"',
      "changes.mjs",
    ],
    [
      "only zeros as the base check all files",
      "/^0+$/",
      "/^0{40}$/",
      "changes.mjs",
    ],
    [
      "a wrong or missing commit is not a green gate",
      "/^[0-9a-f]{64}$/",
      "/^/",
      "changes.mjs",
    ],
    [
      "a long list is cut and a name cannot start a new line",
      'name.replace(/\\p{Cc}/gu, "?")',
      "name",
    ],
    [
      "Dependabot needs no fragment",
      "author === DEPENDABOT",
      "author?.endsWith(DEPENDABOT)",
    ],
  ],
  required: [
    ["a Flyway file needs migration", " && isCounted(file)", ""],
    [
      "a Flyway file that breaks older versions needs the word restore in the body",
      "lossy.length > 0",
      "false",
      "gate.mjs",
    ],
    [
      "a Flyway file that breaks older versions needs the word restore in the body",
      'upgrade?.includes("migration") &&',
      "",
      "gate.mjs",
    ],
    [
      "a none fragment does not replace migration",
      "names.length === 0 ||",
      'names.length === 0 || added[0]?.type === "none" ||',
      "gate.mjs",
    ],
    [
      "a new required value needs config",
      "addRequired(child, ",
      "void (child, ",
    ],
    [
      "a changed schema without a new required value needs nothing",
      "!before.has(name)",
      "true",
    ],
    [
      "a schema that is not JSON stops the gate",
      "throw new CannotCheck(`${SCHEMA} is not JSON`)",
      "return names",
    ],
    [
      "a new secret in a compose file needs config",
      "of composeSecrets(text)",
      "of []",
    ],
    [
      "a new mounted secret needs config",
      "[A-Za-z0-9_.-]*[A-Za-z0-9]",
      "[A-Za-z0-9_.-]+",
    ],
    ["a secret with an old name needs nothing", "if (isCounted(file))", ""],
    [
      "only the list at the top level holds names of secrets",
      "const match = inside &&",
      "const match =",
    ],
    ["a new format sample needs format", "file.startsWith(FORMATS)", "false"],
  ],
};
