// Tests ci/pipeline-report.mjs without GitHub: a small program stands for gh. It gives TEST- answers
// and keeps the issues in a file, so no real issue is opened. Then each planted fault in a copy of
// the scripts must turn the named test red. The planted faults run at the same time.

import assert from "node:assert/strict";
import { execFile, spawnSync } from "node:child_process";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { describe, test } from "node:test";
import { fileURLToPath } from "node:url";
import { checkTimes, percentile, realJobs } from "./pipeline-numbers.mjs";

const CI = path.dirname(fileURLToPath(import.meta.url));
const SELF = path.basename(fileURLToPath(import.meta.url));
const FIRST_DAY = "1970-01-12";
const NEXT_WEEK = "1970-01-19";
const REPOSITORY = { full_name: "artyomsv/scrivener" };
const REQUIRED = [
  { name: "ci gate", workflow: "ci.yml" },
  { name: "security gate", workflow: "security.yml" },
];
const WORKFLOWS = {
  "ci.yml": {
    changes: { needs: [] },
    static: { needs: [] },
    java: { needs: ["changes"] },
    gate: { name: "ci gate", needs: ["changes", "static", "java"] },
  },
  "security.yml": { gate: { name: "security gate", needs: [] } },
};

const work = fs.mkdtempSync(path.join(os.tmpdir(), "pipeline-report-test-"));
process.on("exit", () => fs.rmSync(work, { recursive: true, force: true }));

const GH = `#!/usr/bin/env node
const fs = require("node:fs");
const file = process.env.TEST_ANSWERS;
const state = JSON.parse(fs.readFileSync(file, "utf8"));
const args = process.argv.slice(3);
const after = (name) => (args.includes(name) ? args[args.indexOf(name) + 1] : undefined);
const method = after("--method") ?? "GET";
const [name, query] = args
  .find((arg) => arg.startsWith("repos/"))
  .replace("repos/artyomsv/scrivener/", "")
  .split("?");
const search = new URLSearchParams(query);
const page = Number(search.get("page") ?? 1);
const part = (list) => list.slice((page - 1) * 100, page * 100);
const input = after("--input");
const body = input && JSON.parse(fs.readFileSync(input === "-" ? 0 : input, "utf8"));
state.log.push(method + " " + name);
let answer = {};
const jobs = /^actions\\/runs\\/(\\d+)\\/jobs$/.exec(name);
if (state.broken === name) {
  fs.writeFileSync(file, JSON.stringify(state));
  console.error("gh: TEST-stranger (HTTP 500)");
  process.exit(1);
} else if (name === "actions/runs") {
  const [from, to] = search.get("created").split("..");
  const found = state.runs.filter((run) => run.created_at >= from && run.created_at <= to);
  answer = { total_count: found.length, workflow_runs: part(found.slice(0, 1000)) };
} else if (jobs) {
  answer = { total_count: state.jobs[jobs[1]].length, jobs: part(state.jobs[jobs[1]]) };
} else if (name === "actions/cache/usage") {
  answer = state.cache;
} else if (method === "GET" && name === "issues") {
  answer = part(state.issues);
} else if (method === "POST" && name === "issues") {
  const number = 100 + state.issues.length;
  state.issues.push({ ...body, number, user: { login: "github-actions[bot]" } });
} else if (method === "PATCH") {
  Object.assign(state.issues.find((issue) => "issues/" + issue.number === name), body);
} else if (!name.endsWith("/comments")) {
  process.exit(1);
}
fs.writeFileSync(file, JSON.stringify(state));
console.log(JSON.stringify(answer));
`;

/** A time that lies so many minutes after the start of this day. */
function at(day, minute) {
  const time = Date.parse(`${day}T00:00:00Z`) + minute * 60_000;
  return `${new Date(time).toISOString().slice(0, 19)}Z`;
}

/** A job that was made, started and ended in these minutes. */
function job(name, day, [made, started, ended], change = {}) {
  return {
    name,
    run_attempt: 1,
    runner_id: 1,
    runner_name: "TEST-stranger",
    conclusion: "success",
    created_at: at(day, made),
    started_at: at(day, started),
    completed_at: at(day, ended),
    ...change,
  };
}

const skipped = (name, day, minute) =>
  job(name, day, [minute, minute, minute], {
    runner_id: 0,
    conclusion: "skipped",
  });

// The wait is 1 minute for each job. "static" ends before "java" starts, but "java" does not need it.
function ciJobs(day, java) {
  return [
    job("changes", day, [0, 1, 2]),
    job("static", day, [0, 1, 3]),
    job("java", day, [2, 3, 3 + java]),
    skipped("ui", day, 2),
    job("ci gate", day, [3 + java, 4 + java, 5 + java]),
  ];
}

function makeRun(id, workflow, day, change = {}) {
  return {
    id,
    path: `.github/workflows/${workflow}`,
    event: "pull_request",
    status: "completed",
    conclusion: "success",
    run_attempt: 1,
    created_at: at(day, 0),
    head_sha: String(id % 10).repeat(64),
    head_branch: `TEST-stranger-${id % 10}`,
    display_title: "TEST-stranger",
    actor: { login: "TEST-stranger" },
    repository: REPOSITORY,
    head_repository: REPOSITORY,
    ...change,
  };
}

/** Three pull requests in the week before this day. "java" needs so many minutes. */
function week(day, java, first = 0) {
  const runs = [];
  const jobs = {};
  for (const number of [1, 2, 3]) {
    const start = at(day, -number * 24 * 60).slice(0, 10);
    const [ci, security] = [first + 10 + number, first + 20 + number];
    runs.push(makeRun(ci, "ci.yml", start));
    runs.push(makeRun(security, "security.yml", start));
    jobs[ci] = ciJobs(start, java);
    jobs[security] = [job("security gate", start, [0, 1, 2])];
  }
  return { runs, jobs };
}

function makeState(change = {}) {
  return {
    runs: [],
    jobs: {},
    cache: { active_caches_size_in_bytes: 7e9, active_caches_count: 2 },
    issues: [],
    log: [],
    ...change,
  };
}

/** A repository with three workflows and the answers of GitHub. */
function makeKit(state = {}, files = {}) {
  const root = fs.mkdtempSync(path.join(work, "kit-"));
  const all = {
    "tree/.github/workflows/ci.yml":
      "jobs:\n  changes: {}\n  static: {}\n  java:\n    needs: changes\n  ui:\n    needs: changes\n" +
      "  gate:\n    name: ci gate\n    needs: [changes, static, java, ui]\n",
    "tree/.github/workflows/security.yml":
      "jobs:\n  gate:\n    name: security gate\n",
    "tree/.github/workflows/watch.yml": "jobs:\n  watch: {}\n",
    "tree/ci/required-checks":
      "# TEST\n\nci gate | ci.yml | master | TEST\nsecurity gate | security.yml | master | TEST\n" +
      "images gate | images.yml | - | TEST\n",
    "tree/e2e/quarantine.yaml": "[]\n",
    "bin/gh": GH,
    "answers.json": JSON.stringify(makeState(state)),
    ...files,
  };
  for (const [name, text] of Object.entries(all)) {
    const file = path.join(root, name);
    fs.mkdirSync(path.dirname(file), { recursive: true });
    fs.writeFileSync(file, text, { mode: 0o755 });
  }
  for (const args of [
    ["init", "--quiet"],
    ["add", "--all"],
  ]) {
    const result = spawnSync("git", args, { cwd: path.join(root, "tree") });
    assert.equal(result.status, 0);
  }
  return root;
}

const readState = (root) =>
  JSON.parse(fs.readFileSync(path.join(root, "answers.json"), "utf8"));

function change(root, values) {
  const state = { ...readState(root), ...values };
  fs.writeFileSync(path.join(root, "answers.json"), JSON.stringify(state));
}

function start(root, program, ...args) {
  const result = spawnSync(program, args, {
    encoding: "utf8",
    env: {
      ...process.env,
      PATH: `${path.join(root, "bin")}:${process.env.PATH}`,
      TEST_ANSWERS: path.join(root, "answers.json"),
      DOCVAULT_ROOT: path.join(root, "tree"),
    },
  });
  return {
    code: result.status,
    out: result.stdout,
    all: result.stdout + result.stderr,
  };
}

/** Runs the report. Returns its output, the numbers by code and the warnings of the second week. */
function report(root, day, ...options) {
  const folder = path.join(root, "report");
  const script = path.join(CI, "pipeline-report.mjs");
  const args = [script, "--day", day, ...options, folder];
  const { code, out, all } = start(root, process.execPath, ...args);
  assert.equal(code, 0, all);
  const text = (name) => fs.readFileSync(path.join(folder, name), "utf8");
  const json = JSON.parse(text("pipeline-report.json"));
  const number = (code) => json.numbers.find((row) => row.code === code);
  return { out, json, number, second: text("second-warnings") };
}

/** The value and the state of one row in the table. */
function row(out, label) {
  const line = out.split("\n").find((text) => text.startsWith(`| ${label} |`));
  assert.ok(line, `${label} is not in\n${out}`);
  const cells = line.split("|").map((cell) => cell.trim());
  return `${cells[2]}: ${cells[4]}`;
}

const WAIT = "Wait for a runner, per job";
const TOTAL = "Pull request to the last required check, with the queue";
const WORK = "Pull request to the last required check, only the work";
const CACHE = "Cache of the repository";
const RED = "Red runs that a repeat of the same commit made green";
const REPEATS = "Runs with an attempt above 1";

test("p50 and p90 are values that were measured", () => {
  const ten = [10, 9, 8, 7, 6, 5, 4, 3, 2, 1];
  assert.equal(percentile(ten, 50), 5);
  assert.equal(percentile(ten, 90), 9);
  assert.equal(percentile([1, 2, 100], 90), 100);
  assert.equal(percentile([3], 50), 3);
});

test("no value has no percentile", () => {
  assert.equal(percentile([], 50), null);
});

/** One commit with a run of both workflows. */
function commit(ci, security = [job("security gate", FIRST_DAY, [0, 1, 7])]) {
  const run = { id: 1, created: at(FIRST_DAY, 0) };
  return [
    { ...run, workflow: "ci.yml", jobs: ci },
    { ...run, workflow: "security.yml", jobs: security },
  ];
}

test("the work holds no wait and only the jobs that are needed", () => {
  const times = (...runs) => checkTimes(commit(...runs), REQUIRED, WORKFLOWS);
  // changes 1, java 5, gate 1
  assert.deepEqual(times(ciJobs(FIRST_DAY, 5)), { total: 10, work: 7 });
  const late = [job("security gate", FIRST_DAY, [0, 20, 29])];
  assert.deepEqual(times(ciJobs(FIRST_DAY, 5), late), { total: 29, work: 9 });
});

test("each part of a matrix counts, and the slowest one decides", () => {
  const jobs = [
    job("java (TEST-1)", FIRST_DAY, [0, 0, 4]),
    job("java (TEST-2)", FIRST_DAY, [0, 0, 6]),
    job("changes", FIRST_DAY, [0, 0, 2]),
    job("ci gate", FIRST_DAY, [6, 6, 7]),
  ];
  const { work: worked } = checkTimes(commit(jobs), REQUIRED, WORKFLOWS);
  assert.equal(worked, 9);
});

test("a commit without the result of each check has no time", () => {
  const gate = (conclusion) => [
    job("security gate", FIRST_DAY, [0, 1, 2], { conclusion }),
  ];
  const time = (...runs) => checkTimes(commit(...runs), REQUIRED, WORKFLOWS);
  assert.equal(time(ciJobs(FIRST_DAY, 5), gate("cancelled")), null);
  assert.equal(time(ciJobs(FIRST_DAY, 5), []), null);
  assert.equal(time(ciJobs(FIRST_DAY, 5), gate("failure")).total, 10);
});

test("a copied job and a job without a runner are no jobs", () => {
  const copy = job("java", FIRST_DAY, [30, 3, 8], { run_attempt: 2 });
  const waiting = job("java", FIRST_DAY, [1, 1, 1], {
    runner_id: 0,
    conclusion: "cancelled",
  });
  const real = job("java", FIRST_DAY, [30, 31, 36], { run_attempt: 2 });
  assert.deepEqual(realJobs([copy, waiting, real]), [real]);
});

test("the report shows wait and work as two numbers", () => {
  const root = makeKit(week(FIRST_DAY, 5));
  const { out, number } = report(root, FIRST_DAY);
  assert.equal(row(out, TOTAL), "10.0 / 10.0 min: -");
  assert.equal(row(out, WORK), "7.0 / 7.0 min: ok");
  assert.equal(row(out, WAIT), "1.0 / 1.0 min: ok");
  assert.deepEqual(number("checks-work").values, { p50: 7, p90: 7, count: 3 });
  // changes 1, static 2, java 5, gate 1, security gate 1
  assert.equal(
    row(out, "Runner minutes per pull request"),
    "10.0 / 10.0 min: -",
  );
  assert.equal(row(out, "Jobs per commit of a pull request, p50"), "5: ok");
  assert.equal(row(out, CACHE), "7000 MB in 2 caches: ok");
});

test("a number without data is a dash and never 0", () => {
  const { out, json, number } = report(makeKit(), FIRST_DAY);
  const measured = [CACHE, "Tests in quarantine"];
  const rows = out.split("\n").filter((line) => /^\| (?!Number)/.test(line));
  assert.equal(rows.length, json.numbers.length);
  for (const line of rows) {
    if (measured.some((label) => line.startsWith(`| ${label} |`))) continue;
    assert.match(line, /^\| [^|]+ \| - \| [^|]+ \| - \|$/);
  }
  assert.deepEqual(number("runner-wait").values, {
    p50: null,
    p90: null,
    count: 0,
  });
  assert.equal(number("runner-wait").warning, null);
  assert.equal(number("release").values, null);
});

test("a slow week gives a hint and a second one opens one issue", () => {
  const root = makeKit(week(FIRST_DAY, 20));
  const file = path.join(root, "report", "second-warnings");
  const issue = path.join(CI, "watch-issue.sh");
  const titles = () => readState(root).issues.map(({ title }) => title);

  const first = report(root, FIRST_DAY);
  assert.equal(row(first.out, WORK), "22.0 / 22.0 min: warning");
  assert.equal(first.second, "");
  assert.equal(start(root, issue, "--numbers", file).code, 0);
  assert.deepEqual(titles(), ["Pipeline report"]);
  assert.match(readState(root).issues[0].body, /Warnings: checks-work$/m);

  change(root, week(NEXT_WEEK, 20, 100));
  const second = report(root, NEXT_WEEK);
  const text = `${WORK}: 22.0 / 22.0 min. Warning when: p90 over 15 min`;
  assert.equal(second.second, `${text}\n`);
  assert.equal(start(root, issue, "--numbers", file).code, 0);
  assert.deepEqual(titles(), ["Pipeline report", "Pipeline warning"]);
  assert.ok(readState(root).issues[1].body.endsWith(`\n- ${text}`));

  assert.equal(start(root, issue, "--numbers", file).code, 0);
  assert.equal(titles().length, 2);
});

test("a slow week after a good one is no second warning", () => {
  const root = makeKit(week(FIRST_DAY, 5));
  report(root, FIRST_DAY);
  change(root, week(NEXT_WEEK, 20, 100));
  assert.equal(report(root, NEXT_WEEK).second, "");
});

test("a report of the same day or of a month ago is not the week before", () => {
  const root = makeKit(week(FIRST_DAY, 20));
  report(root, FIRST_DAY);
  assert.equal(report(root, FIRST_DAY).second, "");
  const lines = readState(root).issues[0].body.match(/^- .*$/gm);
  assert.equal(lines.length, 1);
  change(root, week("1970-02-09", 20, 100));
  assert.equal(report(root, "1970-02-09").second, "");
});

test("the issue gets one line each week, the newest first", () => {
  const root = makeKit(week(FIRST_DAY, 5));
  report(root, FIRST_DAY);
  report(root, NEXT_WEEK);
  const { issues, log } = readState(root);
  assert.equal(issues.length, 1);
  const lines = issues[0].body.match(/^- .*$/gm);
  assert.deepEqual(lines, [
    "- 1970-01-19: checks -, only the work -, wait per job -, runner time per pull request -, " +
      "red without a change -, cache 7000 MB in 2 caches. Warnings: none",
    "- 1970-01-12: checks 10.0 / 10.0 min, only the work 7.0 / 7.0 min, " +
      "wait per job 1.0 / 1.0 min, runner time per pull request 10.0 / 10.0 min, " +
      "red without a change 0 of 6, cache 7000 MB in 2 caches. Warnings: none",
  ]);
  assert.deepEqual(
    log.filter((call) => !call.startsWith("GET")),
    ["POST issues", "PATCH issues/100"],
  );
});

test("no name of a person or a branch is in the report", () => {
  const stranger = { login: "TEST-stranger" };
  const issues = [
    { number: 1, title: "Pipeline report", user: stranger, body: "TEST" },
  ];
  const root = makeKit({ ...week(FIRST_DAY, 5), issues });
  const { out, json, second } = report(root, FIRST_DAY);
  const [old, own] = readState(root).issues;
  assert.equal(old.body, "TEST");
  const written = [out, JSON.stringify(json), second, own.title, own.body];
  assert.doesNotMatch(written.join("\n"), /stranger/i);
});

test("a run of a fork and a run of another workflow do not count", () => {
  const { runs, jobs } = week(FIRST_DAY, 5);
  const fork = { full_name: "TEST/scrivener" };
  const day = at(FIRST_DAY, -60).slice(0, 10);
  runs.push(makeRun(91, "ci.yml", day, { head_repository: fork }));
  runs.push(makeRun(92, "TEST.yml", day));
  runs.push(makeRun(93, "ci.yml", day, { status: "in_progress" }));
  const { json } = report(makeKit({ runs, jobs }), FIRST_DAY);
  assert.equal(json.runs, 6);
  assert.equal(json.sampled, 6);
});

test("only the 7 days before the day count", () => {
  const { runs, jobs } = week(FIRST_DAY, 5);
  runs.push(makeRun(94, "ci.yml", FIRST_DAY));
  runs.push(makeRun(95, "ci.yml", "1970-01-04"));
  const { json } = report(makeKit({ runs, jobs }), FIRST_DAY);
  assert.equal(json.runs, 6);
  assert.equal(`${json.from} ${json.to}`, "1970-01-05 1970-01-11");
});

test("a repeat counts, and a red run that became green is red without a change", () => {
  const { runs, jobs } = week(FIRST_DAY, 5);
  const day = runs[0].created_at.slice(0, 10);
  runs[0].run_attempt = 2;
  runs[2].run_attempt = 2;
  const again = { run_attempt: 2 };
  const id = runs[0].id;
  jobs[id][2].conclusion = "failure";
  jobs[id][4].conclusion = "failure";
  jobs[id].push(job("static", day, [60, 1, 3], again));
  jobs[id].push(job("java", day, [60, 61, 67], again));
  jobs[id].push(job("ci gate", day, [67, 68, 69], again));
  const { out } = report(makeKit({ runs, jobs }), FIRST_DAY);
  assert.equal(
    row(out, REPEATS),
    "ci.yml 2 of 3, security.yml 0 of 3: warning",
  );
  assert.equal(row(out, RED), "1 of 6: warning");
  // The time of the first attempt. Before the second one a person thinks.
  assert.equal(row(out, TOTAL), "10.0 / 10.0 min: -");
  assert.equal(row(out, WORK), "7.0 / 7.0 min: ok");
  // One pull request has 7 minutes more, for java and the gate.
  assert.equal(
    row(out, "Runner minutes per pull request"),
    "10.0 / 17.0 min: -",
  );
});

test("the calls have a limit, and a pull request is read whole or not", () => {
  // 3 calls for the cache, the issues and the runs, then 2 for each pull request.
  const root = makeKit(week(FIRST_DAY, 5));
  const { json } = report(root, FIRST_DAY, "--calls", "8");
  assert.equal(json.runs, 6);
  assert.equal(json.sampled, 4);
  assert.equal(json.calls, 7);
  const read = readState(root).log.filter((call) => call.startsWith("GET"));
  assert.equal(read.length, 7);
});

test("a repeated run that was not read gives a dash", () => {
  const { runs, jobs } = week(FIRST_DAY, 5);
  runs[0].run_attempt = 2;
  const root = makeKit({ runs, jobs });
  assert.equal(row(report(root, FIRST_DAY, "--calls", "3").out, RED), "-: -");
});

test("more runs than one search finds are all read", () => {
  const { runs, jobs } = week(FIRST_DAY, 5);
  for (let id = 1001; id <= 2100; id += 1) {
    const created = at("1970-01-06", id % 1000);
    runs.push(makeRun(id, "watch.yml", FIRST_DAY, { created_at: created }));
  }
  const root = makeKit({ runs, jobs });
  assert.equal(report(root, FIRST_DAY, "--calls", "3").json.runs, 1106);
});

test("the way from a merge to its candidate", () => {
  const { runs, jobs } = week(FIRST_DAY, 5);
  const day = "1970-01-10";
  const push = (id, change) => makeRun(id, "images.yml", day, change);
  runs.push(push(31, { event: "push" }));
  runs.push(push(34, { event: "push", conclusion: "cancelled" }));
  runs.push(push(35, { event: "pull_request" }));
  jobs[31] = [job("candidate", day, [10, 11, 13])];
  jobs[34] = [];
  jobs[35] = [];
  const workflow = "jobs:\n  candidate: {}\n  gate:\n    name: images gate\n";
  const files = { "tree/.github/workflows/images.yml": workflow };
  const { out } = report(makeKit({ runs, jobs }, files), FIRST_DAY);
  assert.equal(row(out, "Merge to candidate"), "13.0 / 13.0 min: warning");
  const without = "Commits on master without a candidate";
  assert.equal(row(out, without), "1 of 2: warning");
  files["tree/.github/workflows/images.yml"] =
    "jobs:\n  images:\n    name: images gate\n";
  const only = report(makeKit({ runs, jobs }, files), FIRST_DAY);
  assert.equal(row(only.out, without), "-: -");
});

test("the red nights since the newest green full run", () => {
  const night = (id, day, conclusion, event = "schedule") =>
    makeRun(id, "nightly.yml", day, { conclusion, event });
  const runs = [
    night(41, "1970-01-08", "success"),
    night(42, "1970-01-09", "failure"),
    night(43, "1970-01-10", "cancelled"),
    night(44, "1970-01-11", "success", "workflow_dispatch"),
  ];
  const jobs = { 41: [], 42: [], 43: [], 44: [] };
  const files = {
    "tree/.github/workflows/nightly.yml": "jobs:\n  result: {}\n",
  };
  const value = (list) =>
    row(
      report(makeKit({ runs: list, jobs }, files), FIRST_DAY).out,
      "Full runs red in a row",
    );
  assert.equal(value(runs), "2, the newest green one is of 1970-01-08: ok");
  runs[0].conclusion = "failure";
  assert.equal(value(runs), "3, no green one in this week: warning");
  assert.equal(value([]), "-: -");
});

test("a full cache and an old entry in quarantine are warnings", () => {
  const files = {
    "tree/e2e/quarantine.yaml":
      "- title: TEST\n  until: 1970-01-13\n- title: TEST\n  until: 1970-01-11\n",
  };
  const cache = {
    active_caches_size_in_bytes: 7e9 + 1,
    active_caches_count: 1,
  };
  const { out } = report(makeKit({ cache }, files), FIRST_DAY);
  assert.equal(row(out, CACHE), "7000 MB in 1 caches: warning");
  const quarantine = "2, the first ends on 1970-01-11: warning";
  assert.equal(row(out, "Tests in quarantine"), quarantine);
});

test("without an answer of GitHub there is no report and no issue", () => {
  for (const broken of ["actions/runs", "actions/cache/usage", "issues"]) {
    const root = makeKit({ ...week(FIRST_DAY, 5), broken });
    const script = path.join(CI, "pipeline-report.mjs");
    const args = [script, "--day", FIRST_DAY, path.join(root, "report")];
    const { code, out, all } = start(root, process.execPath, ...args);
    assert.equal(code, 2, all);
    assert.equal(out, "");
    assert.ok(all.includes(`GitHub: HTTP 500 for ${broken}`), all);
    assert.doesNotMatch(all, /stranger/);
    assert.deepEqual(
      readState(root).log.filter((call) => !call.startsWith("GET")),
      [],
    );
  }
});

/** True when the workflow has one schedule, a weekly one, and writes the report. */
function weeklyStartWorks(text) {
  const crons = [...text.matchAll(/- cron: "([^"]+)"/g)].map(
    ([, cron]) => cron,
  );
  return (
    crons.length === 1 &&
    / [0-6]$/.test(crons[0]) &&
    /^ +run: node ci\/pipeline-report\.mjs /m.test(text)
  );
}

// watch.yml sees a missing start and a red run, but not a run that writes nothing.
if (!process.env.TEST_PLANTED) {
  test("pipeline-numbers.yml writes the report once a week", () => {
    const file = path.join(CI, "../.github/workflows/pipeline-numbers.yml");
    const text = fs.readFileSync(file, "utf8");
    assert.ok(weeklyStartWorks(text));
    const cron = '- cron: "41 6 * * 1"';
    for (const [code, fault] of [
      [cron, '- cron: "41 6 * * *"'],
      [cron, `${cron}\n    - cron: "11 6 * * *"`],
      ["run: node ci/pipeline-report.mjs", "run: true #"],
    ]) {
      assert.equal(text.split(code).length, 2, `${code} is not there once`);
      assert.equal(weeklyStartWorks(text.replace(code, () => fault)), false);
    }
  });
}

const NUMBERS = "pipeline-numbers.mjs";
const REPORT = "pipeline-report.mjs";
const FAULTS = [
  [
    "p50 and p90 are values that were measured",
    NUMBERS,
    "Math.ceil(",
    "Math.floor(",
  ],
  [
    "no value has no percentile",
    NUMBERS,
    "values.length === 0) return null",
    "values.length === 0) return 0",
  ],
  [
    "a number without data is a dash and never 0",
    NUMBERS,
    "values.length === 0) return null",
    "values.length === 0) return 0",
  ],
  [
    "the report shows wait and work as two numbers",
    NUMBERS,
    "minutes(job.started_at, job.completed_at)",
    "minutes(job.created_at, job.completed_at)",
  ],
  [
    "the report shows wait and work as two numbers",
    NUMBERS,
    "minutes(job.created_at, job.started_at)",
    "minutes(job.created_at, job.completed_at)",
  ],
  [
    "the work holds no wait and only the jobs that are needed",
    NUMBERS,
    "endOf(need, needsOf(need))",
    "endOf(need, [])",
  ],
  [
    "each part of a matrix counts, and the slowest one decides",
    NUMBERS,
    "name.startsWith(`${title} (`)",
    "false",
  ],
  [
    "a commit without the result of each check has no time",
    NUMBERS,
    '["success", "failure"].includes(gate?.conclusion)',
    "gate",
  ],
  [
    "a copied job and a job without a runner are no jobs",
    NUMBERS,
    "Date.parse(job.completed_at) >= Date.parse(job.created_at)",
    "true",
  ],
  [
    "a copied job and a job without a runner are no jobs",
    NUMBERS,
    "job.runner_id > 0",
    "true",
  ],
  [
    "a slow week gives a hint and a second one opens one issue",
    NUMBERS,
    "age >= 5 && age <= 10",
    "false",
  ],
  [
    "a slow week after a good one is no second warning",
    NUMBERS,
    "row.warning && before.has(row.code)",
    "row.warning",
  ],
  [
    "a report of the same day or of a month ago is not the week before",
    NUMBERS,
    "age >= 5",
    "age >= 0",
  ],
  [
    "a report of the same day or of a month ago is not the week before",
    NUMBERS,
    "age <= 10",
    "age <= 40",
  ],
  [
    "the issue gets one line each week, the newest first",
    NUMBERS,
    "[line, ...old]",
    "[...old, line]",
  ],
  [
    "a repeat counts, and a red run that became green is red without a change",
    NUMBERS,
    "job.run_attempt === 1) ?? []",
    "true) ?? []",
  ],
  [
    "a repeat counts, and a red run that became green is red without a change",
    NUMBERS,
    "RED.includes(job.conclusion)",
    "true",
  ],
  [
    "the red nights since the newest green full run",
    NUMBERS,
    ' && run.event === "schedule"',
    "",
  ],
  [
    "a full cache and an old entry in quarantine are warnings",
    NUMBERS,
    "end < today",
    "end < ends[0]",
  ],
  [
    "no name of a person or a branch is in the report",
    REPORT,
    "one.user?.login === AUTHOR",
    "true",
  ],
  [
    "without an answer of GitHub there is no report and no issue",
    REPORT,
    "/HTTP \\d{3}/",
    "/.+/",
  ],
  [
    "a run of a fork and a run of another workflow do not count",
    REPORT,
    "run.head_repository?.full_name !== REPOSITORY ||",
    "",
  ],
  ["only the 7 days before the day count", REPORT, "end - 1000", "end + DAY"],
  [
    "the calls have a limit, and a pull request is read whole or not",
    REPORT,
    "calls + open.length > maxCalls",
    "calls > maxCalls",
  ],
  [
    "a repeated run that was not read gives a dash",
    REPORT,
    "allRepeated ?",
    "true ?",
  ],
  [
    "more runs than one search finds are all read",
    REPORT,
    "first.total_count > MAX_FOUND",
    "false",
  ],
  [
    "more runs than one search finds are all read",
    REPORT,
    "page = 2;",
    "page = 3;",
  ],
  [
    "without an answer of GitHub there is no report and no issue",
    REPORT,
    "process.exitCode = 2",
    "process.exitCode = 0",
  ],
];

/** Runs the tests of a file without waiting. Returns the exit code and the output. */
function startTests(args, values) {
  const env = { ...process.env, ...values };
  // With this variable a test run inside a test run does nothing.
  delete env.NODE_TEST_CONTEXT;
  const all = ["--test", "--test-reporter=tap", ...args];
  const options = { encoding: "utf8", env, maxBuffer: Infinity };
  return new Promise((resolve) => {
    execFile(process.execPath, all, options, (error, stdout) => {
      resolve({ code: error ? error.code : 0, stdout });
    });
  });
}

/** Runs one test in a copy of the scripts. With a change it must turn red. */
async function redInCopy(title, change) {
  const copy = fs.mkdtempSync(path.join(work, "copy-"));
  const names = [NUMBERS, REPORT, SELF, "watch-issue.sh", "load-tool.sh"];
  for (const name of [...names, "tools.lock"]) {
    fs.copyFileSync(path.join(CI, name), path.join(copy, name));
  }
  change(copy);
  const args = [`--test-name-pattern=^${title}$`, path.join(copy, SELF)];
  const { stdout } = await startTests(args, { TEST_PLANTED: "1" });
  const lines = stdout.split("\n").map((line) => line.trim());
  const [result] = lines.filter(
    (line) => /^(not )?ok /.test(line) && line.endsWith(` - ${title}`),
  );
  assert.ok(result, stdout);
  return result.startsWith("not ok");
}

function plant([title, file, code, fault]) {
  test(`planted fault "${fault}": ${title}`, async () => {
    const red = await redInCopy(title, (copy) => {
      const text = fs.readFileSync(path.join(copy, file), "utf8");
      assert.equal(text.split(code).length, 2, `${code} is not there once`);
      fs.writeFileSync(
        path.join(copy, file),
        text.replace(code, () => fault),
      );
    });
    assert.ok(red, "no test found it");
  });
}

// A fault that changes nothing, so nobody finds it.
const BROKEN = [
  ["only the 7 days before the day count", REPORT, "end - 1000", "end - 1000"],
];
const broken = process.env.BROKEN_FAULTS === "yes";
const planted = process.env.TEST_PLANTED === "1";

if (!planted) {
  const faults = broken ? BROKEN : FAULTS;
  const titles = new Set(faults.map(([title]) => title));
  const concurrency = os.availableParallelism();
  describe("planted faults", { concurrency }, () => {
    test("a copy without a fault is green", async () => {
      for (const title of titles) {
        assert.equal(await redInCopy(title, () => {}), false, title);
      }
    });
    for (const fault of faults) plant(fault);
  });
}

if (!planted && !broken) {
  test("a planted fault that nobody finds turns this test red", async () => {
    const args = ["--test-name-pattern=planted fault", path.join(CI, SELF)];
    const result = await startTests(args, { BROKEN_FAULTS: "yes" });
    assert.equal(result.code, 1, result.stdout);
    assert.match(result.stdout, /^\s*ok [0-9]+ - a copy without a fault/m);
    assert.match(result.stdout, /^\s*not ok [0-9]+ - planted fault "end/m);
  });
}
