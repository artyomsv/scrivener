// Tests ci/browser-set.mjs with small TEST reports and planted faults.

import assert from "node:assert/strict";
import { spawnSync } from "node:child_process";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { test } from "node:test";
import { fileURLToPath } from "node:url";
import {
  compare,
  MAX_SECONDS,
  namesIn,
  NEAR,
  patternsOf,
  readParts,
  record,
  timeOf,
  workersOf,
} from "./browser-set.mjs";

const SCRIPT = fileURLToPath(new URL("browser-set.mjs", import.meta.url));

const spec = (file, title, { project = "pr", status = "expected" } = {}) => ({
  title,
  file,
  tests: [
    {
      projectName: project,
      status,
      results: status === "none" ? [] : [{ status: "passed" }],
    },
  ],
});
/** A report of Playwright: one file with a test, and one in a "describe". */
const report = (...specs) => ({
  suites: specs.map((one) => ({
    title: one.file,
    file: one.file,
    specs: [one],
  })),
});

const A = spec("start/TEST-a.spec.ts", "TEST a");
const B = spec("setup/TEST-b.spec.ts", "TEST b");
const C = spec("login/TEST-c.spec.ts", "TEST c", { project: "serial" });
const NAME_B = "pr setup/TEST-b.spec.ts › TEST b";
const ALL = report(A, B, C);

const run = (words, environment = {}, cwd = undefined) =>
  spawnSync(process.execPath, [SCRIPT, ...words], {
    env: environment,
    cwd,
    encoding: "utf8",
  });

test("each test in one part is good", () => {
  const parts = [record(ALL, [report(A), report(C)]), record(ALL, [report(B)])];
  assert.deepEqual(compare(parts), []);
});

test("planted fault: a test in no part", () => {
  const all = report(A, B, C, spec("setup/TEST-d.spec.ts", "TEST d"));
  const parts = [record(all, [report(A, C)]), record(all, [report(B)])];
  assert.deepEqual(compare(parts), [
    '"pr setup/TEST-d.spec.ts › TEST d" ran in no part',
  ]);
});

test("planted fault: a skipped test, and one that did not start", () => {
  for (const status of ["skipped", "none"]) {
    const lost = spec(B.file, B.title, { status });
    const parts = [record(ALL, [report(A, C)]), record(ALL, [report(lost)])];
    assert.deepEqual(compare(parts), [
      "part 2 ran no test",
      `"${NAME_B}" ran in no part`,
    ]);
  }
});

test("planted fault: a test in two parts, or two times in one", () => {
  const twice = [record(ALL, [report(A, B, C)]), record(ALL, [report(B)])];
  assert.deepEqual(compare(twice), [
    `"${NAME_B}" ran more than once, in the parts 1 and 2`,
  ]);
  const same = [record(ALL, [report(A, C)]), record(ALL, [report(B, B)])];
  assert.deepEqual(compare(same), [
    `"${NAME_B}" ran more than once, in the parts 2 and 2`,
  ]);
});

test("planted fault: the parts saw other tests", () => {
  const parts = [
    record(ALL, [report(A, C)]),
    record(report(A, B), [report(B)]),
  ];
  assert.deepEqual(compare(parts), ["the parts did not see the same tests"]);
});

test("planted fault: an empty list, and two tests with one name", () => {
  const empty = { all: [], ran: [] };
  assert.ok(compare([empty, empty]).includes("the list of all tests is empty"));
  const double = record(report(A, A, B), [report(A)]);
  assert.ok(compare([double, double]).includes("two tests have the same name"));
});

test("planted fault: a test that is not in the list", () => {
  assert.throws(
    () => record(report(A), [report(B)]),
    /"pr setup\/TEST-b.spec.ts › TEST b" ran, but it is not in the list/,
  );
});

test("a name has the browser project, the file and each title", () => {
  const inside = {
    suites: [
      {
        title: A.file,
        specs: [],
        suites: [{ title: "TEST group", specs: [A] }],
      },
    ],
  };
  assert.deepEqual(namesIn(inside, true), [
    "pr start/TEST-a.spec.ts › TEST group › TEST a",
  ]);
});

const ENTRIES = [
  { name: "start", folder: true },
  { name: "setup", folder: true },
  { name: "TEST-new", folder: true },
  { name: "TEST-loose.spec.ts", folder: false },
];

test("part 1 runs each folder and file without a row", () => {
  const parts = readParts("# TEST\n\nsetup 2\n");
  assert.deepEqual(patternsOf("1", ENTRIES, parts), [
    "tests/start/",
    "tests/TEST-new/",
    "tests/TEST-loose\\.spec\\.ts$",
  ]);
  assert.deepEqual(patternsOf("2", ENTRIES, parts), ["tests/setup/"]);
});

test("planted fault: a folder in the list that does not exist", () => {
  assert.throws(
    () => patternsOf("1", ENTRIES, readParts("setup 2\nset 2\n")),
    /names set, and e2e\/tests has no such folder/,
  );
});

test("the list needs good rows", () => {
  for (const row of ["", "setup", "setup 1", "setup 3", "setup 2 x", "a/b 2"]) {
    assert.throws(() => readParts(`${row}\n`), /bad row or none/);
  }
  assert.throws(() => readParts("setup 2\nsetup 2\n"), /names setup twice/);
});

test("the list of this repository gives each folder to one part", () => {
  const root = path.dirname(path.dirname(SCRIPT));
  const lines = ["1", "2"].flatMap((part) => {
    const { status, stdout, stderr } = run(["files", part], {}, root);
    assert.equal(status, 0, stderr);
    return stdout.trim().split("\n");
  });
  const folders = fs
    .readdirSync(path.join(root, "e2e/tests"))
    .filter((name) => !name.startsWith("."))
    .map((name) => `tests/${name}/`);
  assert.deepEqual(lines.sort(), folders.sort());
});

test("record and compare work together", (t) => {
  const folder = fs.mkdtempSync(path.join(os.tmpdir(), "browser-set-"));
  t.after(() => fs.rmSync(folder, { recursive: true }));
  const put = (name, content) =>
    fs.writeFileSync(path.join(folder, name), JSON.stringify(content));
  const environment = {};
  put("all.json", ALL);
  put("pr.json", report(A));
  put("serial.json", report(C));
  const one = run(["record", "1", folder]);
  assert.equal(one.status, 0, one.stderr);
  environment.PART_1 = one.stdout.trim().replace(/^part-1=/, "");
  fs.rmSync(path.join(folder, "serial.json"));
  put("pr.json", report(B));
  environment.PART_2 = run(["record", "2", folder])
    .stdout.trim()
    .replace(/^part-2=/, "");
  const good = run(["compare"], environment);
  assert.equal(good.status, 0, good.stdout + good.stderr);
  assert.match(good.stdout, /exactly one part, 3 tests/);

  const twice = run(["compare"], {
    ...environment,
    PART_2: environment.PART_1,
  });
  assert.equal(twice.status, 1);
  assert.match(
    twice.stdout,
    /RED {2}"pr setup\/TEST-b.spec.ts › TEST b" ran in no part/,
  );
  assert.match(twice.stdout, /ran more than once, in the parts 1 and 2/);

  put("pr.json", report());
  assert.equal(run(["record", "2", folder]).status, 1);
});

test("planted fault: a part that did not say what ran", () => {
  const off = run(["compare"], { PART_1: "off", PART_2: "off" });
  assert.equal(off.status, 0);
  const lost = run(["compare"], { PART_1: "off" });
  assert.equal(lost.status, 2);
  assert.match(lost.stderr, /PART_2 is empty/);
  const half = run(["compare"], { PART_1: "off", PART_2: "{}" });
  assert.equal(half.status, 2);
  assert.match(half.stderr, /only one part had work/);
});

test("the time of the set is in the summary, with a warning near the limit and above it", () => {
  const all = { ...report(A, B), stats: { duration: 125_900 } };
  assert.deepEqual(timeOf(all, MAX_SECONDS[2] * NEAR, "2"), {
    line: "Part 2 of the browser set: 2 tests with @pr in 2:05, with the start of the stack 6:45 of max 7:30",
    warning: undefined,
  });
  assert.match(
    timeOf(all, MAX_SECONDS[2] * NEAR + 1, "2").warning,
    /^Part 2 .* is near its limit: 6:46 of 7:30/,
  );
  assert.match(
    timeOf(all, MAX_SECONDS[2], "2").warning,
    /^Part 2 .* is near its limit: 7:30 of 7:30/,
  );
  // Each part has its own limit.
  assert.match(
    timeOf(all, MAX_SECONDS[1] + 1, "1").warning,
    /^Part 1 .* is above its limit: 4:46 of 4:45/,
  );
  // The full run has all tests on one machine, so it has no limit here.
  assert.equal(timeOf(all, MAX_SECONDS[2] + 1).warning, undefined);
});

test("a part has three workers, and the full run keeps two", () => {
  const words = (...part) => run(["workers", ...part]).stdout;
  assert.deepEqual([words("1"), words("2"), words()], ["3\n", "3\n", "2\n"]);
  assert.equal(workersOf(undefined), 2);
  assert.equal(run(["workers", "3"]).status, 2);
  // The script asks here, and gives the tests no other number.
  const script = fs.readFileSync(
    new URL("browser-set.sh", import.meta.url),
    "utf8",
  );
  const set = script.match(/^ *(?:workers=|reported pr ).*$/gm);
  assert.deepEqual(set, [
    'workers=$(node ci/browser-set.mjs workers ${part:+"$part"})',
    'reported pr --project pr --workers "$workers" --reporter list,json ${patterns[@]+"${patterns[@]}"} ||',
  ]);
});

test("the time comes from the report of the run", () => {
  const folder = fs.mkdtempSync(path.join(os.tmpdir(), "TEST-time-"));
  try {
    const summary = path.join(folder, "summary");
    const all = { ...report(A), stats: { duration: 1000 } };
    fs.writeFileSync(path.join(folder, "pr.json"), JSON.stringify(all));
    const slow = run(["time", folder, "361", "1"], {
      GITHUB_STEP_SUMMARY: summary,
    });
    assert.equal(slow.status, 0);
    assert.match(slow.stdout, /^::warning title=Time::Part 1 /m);
    assert.match(fs.readFileSync(summary, "utf8"), /^- Part 1 .* 6:01 of max/);
    assert.equal(run(["time", folder, "361", "3"]).status, 2);
    assert.equal(run(["time", folder]).status, 2);
    fs.rmSync(path.join(folder, "pr.json"));
    assert.equal(run(["time", folder, "1"]).status, 2);
  } finally {
    fs.rmSync(folder, { recursive: true, force: true });
  }
});
