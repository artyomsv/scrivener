// Tests ci/self-tests.mjs in a small folder with TEST scripts.
import assert from "node:assert/strict";
import { spawnSync } from "node:child_process";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { after, test } from "node:test";
import { fileURLToPath } from "node:url";

const CI = path.dirname(fileURLToPath(import.meta.url));
const work = fs.mkdtempSync(path.join(os.tmpdir(), "self-tests-"));
after(() => fs.rmSync(work, { recursive: true, force: true }));

const JOB = "    runs-on: TEST\n    steps:\n      - run: ";
const CI_FILE = ".github/workflows/ci.yml";
const PATHS = "ci/changes.paths";
/** Nothing is wrong: two jobs with self-tests, one job with another test, and one test in a script. */
const GOOD = {
  [CI_FILE]:
    `on: push\njobs:\n  static:\n${JOB}ci/test-a.sh\n  self-tests-one:\n${JOB}ci/test-b.sh\n` +
    `  self-tests-two:\n${JOB}node --test tools/kit/test/*.test.mjs ci/c.test.mjs\n`,
  [PATHS]:
    "names one self-tests-one self-tests-two\nplace ci/ one\nplace tools/ self-tests-two\n" +
    "extra ci/test-b.sh self-tests-one\nextra ci/b.sh self-tests-one\nextra ci/b.lock self-tests-one\n" +
    "extra ci/g.lock self-tests-one\n" +
    "extra ci/c.* self-tests-two\nextra ci/d.mjs self-tests-two\n",
  "ci/test-a.sh": "ci/a.sh\n",
  "ci/a.sh": "",
  "ci/test-b.sh": '# ci/a.sh\n"$scripts/b.sh" ci/TEST.sh "$root/ci/b.lock"\n',
  "ci/b.sh": "ci/g.lock\n",
  "ci/g.lock": "",
  "ci/b.lock": "",
  "ci/c.test.mjs": 'import { c } from "./c.mjs";\n',
  "ci/c.mjs": 'import { d } from "./d.mjs";\n',
  "ci/d.mjs": "",
  "ci/test-scans.sh": "for test in e; do ./test-$test.sh; done\n",
  "ci/test-e.sh": "",
  "ci/test-f.sh": "",
  "ci/local-parts.list": "TEST  test-f.sh\n",
  ".github/workflows/scans.yml": `jobs:\n  scans:\n${JOB}ci/test-scans.sh\n`,
  "tools/kit/test/k.test.mjs": 'import { kit } from "./kit.mjs";\n',
  "tools/kit/test/kit.mjs": "",
};

/** The exit code and the findings, with these files changed. "null" removes a file. */
function check(changes = {}) {
  const root = fs.mkdtempSync(path.join(work, "tree-"));
  for (const [name, text] of Object.entries({ ...GOOD, ...changes })) {
    if (text === null) continue;
    fs.mkdirSync(path.dirname(path.join(root, name)), { recursive: true });
    fs.writeFileSync(path.join(root, name), text);
  }
  for (const name of ["self-tests.mjs", "changes.sh"]) {
    fs.copyFileSync(path.join(CI, name), path.join(root, "ci", name));
  }
  const { status, stdout } = spawnSync(
    process.execPath,
    [path.join(root, "ci/self-tests.mjs")],
    { encoding: "utf8" },
  );
  const found = [...stdout.matchAll(/^RED {2}(.*)$/gm)].map(([, text]) => text);
  return [status, ...found];
}
const changed = (file, from, to) => {
  assert.ok(GOOD[file].includes(from), `the text is there: ${from}`);
  return check({ [file]: GOOD[file].replace(from, to) });
};
const noStart = (file, job) =>
  `a change of ${file} does not start ${job} (ci/changes.paths)`;

test("each self-test has one job and starts for its files", () => {
  assert.deepEqual(check(), [0]);
});

test("a script with the text of another file does not need its imports", () => {
  const text = 'ci/g.lock\nimport { x } from "../../TEST/x.ts";\n';
  assert.deepEqual(check({ "ci/b.sh": text }), [0]);
});

test("a self-test without a job", () => {
  assert.deepEqual(check({ "ci/test-new.sh": "" }), [
    1,
    "ci/test-new.sh is in no job",
  ]);
  assert.deepEqual(
    changed(CI_FILE, "- run: ci/test-a.sh", "- run: true # ci/test-a.sh"),
    [1, "ci/test-a.sh is in no job"],
  );
  assert.deepEqual(
    changed(
      CI_FILE,
      "      - run: ci/test-a.sh",
      "      # - run: ci/test-a.sh",
    ),
    [1, "ci/test-a.sh is in no job"],
  );
  assert.deepEqual(check({ "ci/local-parts.list": "# test-f.sh\n" }), [
    1,
    "ci/test-f.sh is in no job",
  ]);
  assert.deepEqual(changed("ci/test-scans.sh", "in e;", "in TEST;"), [
    1,
    "ci/test-e.sh is in no job",
  ]);
});

test("a self-test in two jobs, also of two workflows", () => {
  assert.deepEqual(
    changed(
      CI_FILE,
      "- run: ci/test-b.sh",
      "- run: ci/test-b.sh && ci/test-a.sh",
    ),
    [
      1,
      "ci/test-a.sh is in more than one job: ci.yml: static, ci.yml: self-tests-one",
      noStart("ci/a.sh", "self-tests-one"),
      noStart("ci/test-a.sh", "self-tests-one"),
    ],
  );
  const other = `jobs:\n  night:\n${JOB}ci/test-a.sh\n`;
  assert.deepEqual(check({ ".github/workflows/night.yml": other }), [
    1,
    "ci/test-a.sh is in more than one job: ci.yml: static, night.yml: night",
  ]);
});

test("a self-test that makes a repository", () => {
  const text = (makes, reads) =>
    check({
      "ci/test-a.sh": `ci/a.sh\n${reads}\n${makes}\n`,
      "ci/quiet-git.sh": "",
    });
  const reads = '. "$(dirname "$0")/quiet-git.sh"';
  const red = [1, "ci/test-a.sh makes a repository without ci/quiet-git.sh"];
  assert.deepEqual(text("git init -q .", reads), [0]);
  assert.deepEqual(text("git init -q .", ""), red);
  assert.deepEqual(text("git init -q .", `# ${reads}`), red);
  assert.deepEqual(text('  git -C "$copy" init -q', ""), red);
  assert.deepEqual(text("git clone -q a b", ""), red);
  assert.deepEqual(text("git init", ""), red);
  assert.deepEqual(text("(cd x && git init)", ""), red);
  assert.deepEqual(text("git status -q", ""), [0]);
});

test("a commit with ci/quiet-git.sh starts no clean-up of Git", () => {
  const commit = (start) => {
    const script = `${start}
      git init -q "$2"
      git -C "$2" -c user.name=TEST -c user.email=TEST@invalid commit -q --allow-empty -m TEST`;
    const { status, stderr } = spawnSync(
      "bash",
      [
        "-c",
        script,
        "TEST",
        path.join(CI, "quiet-git.sh").replaceAll("\\", "/"),
        fs.mkdtempSync(path.join(work, "git-")).replaceAll("\\", "/"),
      ],
      { encoding: "utf8", env: { ...process.env, GIT_TRACE: "1" } },
    );
    assert.equal(status, 0, stderr);
    return /maintenance|\bgc\b/.test(stderr);
  };
  assert.equal(commit("true"), true, "without the file Git starts it");
  assert.equal(commit('. "$1"'), false);
});

test("a job without a self-test", () => {
  const empty = `${GOOD[CI_FILE]}  self-tests-three:\n${JOB}true\n`;
  assert.deepEqual(check({ [CI_FILE]: empty }), [
    1,
    "the job self-tests-three has no self-test",
  ]);
});

test("a file of a self-test that does not start it", () => {
  for (const [row, file, job] of [
    ["extra ci/test-b.sh self-tests-one\n", "ci/test-b.sh", "self-tests-one"],
    ["extra ci/b.sh self-tests-one\n", "ci/b.sh", "self-tests-one"],
    ["extra ci/b.lock self-tests-one\n", "ci/b.lock", "self-tests-one"],
    // Only the script b.sh names it, not the test.
    ["extra ci/g.lock self-tests-one\n", "ci/g.lock", "self-tests-one"],
    ["extra ci/d.mjs self-tests-two\n", "ci/d.mjs", "self-tests-two"],
  ]) {
    assert.deepEqual(changed(PATHS, row, ""), [1, noStart(file, job)]);
  }
  assert.deepEqual(
    changed(PATHS, "place tools/ self-tests-two", "place tools/ one"),
    [
      1,
      noStart("tools/kit/test/k.test.mjs", "self-tests-two"),
      noStart("tools/kit/test/kit.mjs", "self-tests-two"),
    ],
  );
});

test("nothing to check is a fault", () => {
  assert.deepEqual(changed(CI_FILE, "jobs:", "TEST:"), [2]);
  assert.deepEqual(changed(PATHS, "names one", "TEST one"), [2]);
});
