#!/usr/bin/env node
// Writes the numbers that the pipeline keeps about itself (part 11, section 14).
// pipeline-numbers.yml runs it each week.
//
//   node ci/pipeline-report.mjs [--day <YYYY-MM-DD>] [--calls <number>] <folder>
//
// It looks at the 7 days before this day (UTC), prints the table for the job summary, and writes one
// line into the issue "Pipeline report". In the folder:
//
//   pipeline-report.json  all numbers, for the artifact
//   second-warnings       one line for each warning in two weeks in a row, for ci/watch-issue.sh
//
// GitHub answers one call for the jobs of one run, and permits a workflow 1000 calls in an hour. So
// it reads all runs, but the jobs only of whole pull requests until the limit of calls. A hash chooses
// them, so neither the first days nor the fast pull requests count more.
//
// Names, branches and titles of the answers are dropped at once: strangers can choose them.
// Needs GH_TOKEN with the rights actions: read and issues: write. Exit code 0: done. 2: not done.

import { spawnSync } from "node:child_process";
import { createHash } from "node:crypto";
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";
import { parseArgs } from "node:util";
import {
  calculate,
  groups,
  realJobs,
  secondWarnings,
  summary,
  weekLine,
  withLine,
} from "./pipeline-numbers.mjs";

const REPOSITORY = "artyomsv/scrivener";
const TITLE = "Pipeline report";
// A stranger can open an issue with the same title, but not as this user.
const AUTHOR = "github-actions[bot]";
const TOOLS = path.dirname(fileURLToPath(import.meta.url));
const ROOT = process.env.DOCVAULT_ROOT ?? path.dirname(TOOLS);
const DAY = 24 * 60 * 60 * 1000;
const PAGE = 100;
// GitHub gives not more than this for one search.
const MAX_FOUND = 1000;
const MAX_CALLS = 300;
const TRIES = 3;

let calls = 0;

function program(name, args, input) {
  return spawnSync(name, args, {
    cwd: ROOT,
    input,
    encoding: "utf8",
    maxBuffer: 256 * 1024 * 1024,
  });
}

function output(name, args) {
  const result = program(name, args);
  if (result.status !== 0) {
    throw new Error(`${path.basename(name)} did not work: ${result.stderr}`);
  }
  return result.stdout;
}

function pause(milliseconds) {
  Atomics.wait(new Int32Array(new SharedArrayBuffer(4)), 0, 0, milliseconds);
}

function read(address) {
  for (let turn = 1; ; turn += 1) {
    calls += 1;
    const result = program("gh", ["api", `repos/${REPOSITORY}/${address}`]);
    if (result.status === 0) return JSON.parse(result.stdout);
    if (turn === TRIES) {
      const [reason] = /HTTP \d{3}/.exec(result.stderr ?? "") ?? ["no answer"];
      throw new Error(`GitHub: ${reason} for ${address.split("?")[0]}`);
    }
    pause(turn * 1000);
  }
}

// Without a second try: the first one can have worked, and then there are two issues.
function send(method, address, value) {
  const args = ["api", "--method", method, `repos/${REPOSITORY}/${address}`];
  const result = program(
    "gh",
    [...args, "--input", "-"],
    JSON.stringify(value),
  );
  if (result.status !== 0) throw new Error("GitHub refused the text");
}

function files(...patterns) {
  const list = patterns.map((pattern) => `:(glob)${pattern}`);
  return output("git", ["ls-files", "--", ...list])
    .split("\n")
    .filter(Boolean);
}

/** The jobs of each workflow with their names and needs. */
function readWorkflows(yaml) {
  const result = {};
  for (const file of files(
    ".github/workflows/*.yml",
    ".github/workflows/*.yaml",
  )) {
    const name = path.basename(file);
    if (!/^[a-z0-9-]+\.ya?ml$/.test(name)) {
      throw new Error("a workflow has a name that is not permitted");
    }
    result[name] = Object.fromEntries(
      Object.entries(yaml(file).jobs).map(([key, job]) => [
        key,
        { name: job.name, needs: [job.needs ?? []].flat() },
      ]),
    );
  }
  return result;
}

/** The required checks of the workflows that exist. */
function readRequired(workflows) {
  const required = fs
    .readFileSync(path.join(ROOT, "ci/required-checks"), "utf8")
    .split("\n")
    .filter((line) => line.trim() && !line.startsWith("#"))
    .map((line) => line.split("|").map((part) => part.trim()))
    .map(([name, workflow]) => ({ name, workflow }))
    .filter(({ workflow }) => workflow in workflows);
  if (required.length === 0) throw new Error("no required check found");
  return required;
}

function readQuarantine(yaml) {
  const lists = files("**/quarantine.yaml").map((file) => yaml(file) ?? []);
  const ends = lists.flat().map((entry) => entry.until);
  if (!ends.every((end) => /^\d{4}-\d{2}-\d{2}$/.test(end))) {
    throw new Error("an entry in quarantine has no end date");
  }
  return lists.length === 0 ? null : ends;
}

function readCache() {
  const answer = read("actions/cache/usage");
  const bytes = answer.active_caches_size_in_bytes;
  const count = answer.active_caches_count;
  if (!Number.isInteger(bytes) || !Number.isInteger(count)) {
    throw new Error("cannot read the size of the cache");
  }
  return { bytes, count };
}

/** All runs that were made between two times. A search that finds too much is cut into halves. */
function readRuns(from, to) {
  const time = (value) => `${new Date(value).toISOString().slice(0, 19)}Z`;
  const address = `actions/runs?per_page=${PAGE}&created=${time(from)}..${time(to)}`;
  const first = read(`${address}&page=1`);
  if (!Number.isInteger(first.total_count)) {
    throw new Error("cannot read the runs");
  }
  if (first.total_count > MAX_FOUND) {
    const middle = from + Math.floor((to - from) / 2000) * 1000;
    if (middle === from) throw new Error("too many runs in one second");
    return [...readRuns(from, middle), ...readRuns(middle + 1000, to)];
  }
  const runs = [...first.workflow_runs];
  for (let page = 2; (page - 1) * PAGE < first.total_count; page += 1) {
    runs.push(...read(`${address}&page=${page}`).workflow_runs);
  }
  return runs;
}

/** Our ended runs, without any text that a stranger can choose. */
function ownRuns(answers, workflows) {
  const units = new Map();
  const result = new Map();
  for (const run of answers) {
    const workflow = path.basename(run.path ?? "");
    if (
      run.path !== `.github/workflows/${workflow}` ||
      !(workflow in workflows) ||
      run.repository?.full_name !== REPOSITORY ||
      run.head_repository?.full_name !== REPOSITORY ||
      run.status !== "completed"
    ) {
      continue;
    }
    // GitHub empties the list of pull requests of a run after the merge, but the branch stays.
    const pull = run.event === "pull_request";
    const key = pull ? `branch ${run.head_branch}` : `commit ${run.head_sha}`;
    if (!units.has(key)) units.set(key, units.size + 1);
    result.set(run.id, {
      id: run.id,
      workflow,
      event: run.event,
      commit: run.head_sha,
      unit: units.get(key),
      created: run.created_at,
      attempt: run.run_attempt,
      result: run.conclusion,
    });
  }
  return [...result.values()];
}

function readJobs(run) {
  const jobs = [];
  for (let page = 1, total = 1; (page - 1) * PAGE < total; page += 1) {
    const answer = read(
      `actions/runs/${run.id}/jobs?filter=all&per_page=${PAGE}&page=${page}`,
    );
    if (!Number.isInteger(answer.total_count)) {
      throw new Error("cannot read the jobs of a run");
    }
    total = answer.total_count;
    jobs.push(...answer.jobs);
  }
  return { ...run, jobs };
}

/** The jobs of the repeated runs, and of whole units in the order of a hash. */
function readSample(runs, maxCalls) {
  const read = new Map();
  const readAll = (list) => {
    const open = list.filter((run) => !read.has(run.id));
    if (calls + open.length > maxCalls) return false;
    open.forEach((run) => read.set(run.id, readJobs(run)));
    return true;
  };
  const repeated = runs.filter((run) => run.attempt > 1);
  const allRepeated = readAll(repeated);
  const units = groups(runs, "unit");
  const hash = ([run]) =>
    createHash("sha256").update(String(run.id)).digest("hex");
  units.sort((a, b) => (hash(a) < hash(b) ? -1 : 1));
  const sample = [];
  for (const unit of units) {
    if (!readAll(unit)) break;
    sample.push(...unit.map((run) => read.get(run.id)));
  }
  return {
    sample,
    repeated: allRepeated ? repeated.map((run) => read.get(run.id)) : null,
  };
}

function readIssue() {
  const issues = [];
  for (let page = 1; ; page += 1) {
    const answer = read(`issues?state=open&per_page=${PAGE}&page=${page}`);
    issues.push(...answer);
    if (answer.length < PAGE) break;
  }
  const [issue] = issues
    .filter((one) => !one.pull_request && one.title === TITLE)
    .filter((one) => one.user?.login === AUTHOR)
    .sort((a, b) => a.number - b.number);
  return { number: issue?.number, body: issue?.body ?? "" };
}

function writeIssue(number, lines) {
  const body =
    "`pipeline-numbers.yml` writes one line each week (part 11, section 14). The newest week is the first. " +
    "Two times are p50 / p90, and a dash is a number that does not exist yet. All numbers are in " +
    `the summary of the run.\n\n${lines.join("\n")}\n`;
  if (number === undefined) send("POST", "issues", { title: TITLE, body });
  else send("PATCH", `issues/${number}`, { body });
}

function main() {
  const { values, positionals } = parseArgs({
    options: {
      day: { type: "string", default: new Date().toISOString().slice(0, 10) },
      calls: { type: "string", default: String(MAX_CALLS) },
    },
    allowPositionals: true,
  });
  const day = values.day;
  const end = Date.parse(`${day}T00:00:00Z`);
  const maxCalls = Number(values.calls);
  if (positionals.length !== 1 || !end || !Number.isInteger(maxCalls)) {
    throw new Error("give one folder, a day like 1970-01-02 and a number");
  }
  const [folder] = positionals;

  const yq = output("bash", [path.join(TOOLS, "load-tool.sh"), "yq"]).trim();
  const yaml = (file) =>
    JSON.parse(output(yq, ["--output-format", "json", "explode(.)", file]));
  const workflows = readWorkflows(yaml);
  const required = readRequired(workflows);
  const quarantine = readQuarantine(yaml);
  const cache = readCache();
  const issue = readIssue();
  const runs = ownRuns(readRuns(end - 7 * DAY, end - 1000), workflows);
  const { sample, repeated } = readSample(runs, maxCalls);
  const rows = calculate({
    runs,
    sample,
    repeated,
    workflows,
    required,
    cache,
    quarantine,
    today: day,
  });

  const about = {
    from: new Date(end - 7 * DAY).toISOString().slice(0, 10),
    to: new Date(end - DAY).toISOString().slice(0, 10),
    runs: runs.length,
    sampled: sample.length,
    jobs: sample.flatMap((run) => realJobs(run.jobs)).length,
  };
  const numbers = rows.map((row) => ({
    code: row.code,
    values: row.values,
    warning: row.warning,
  }));
  const second = secondWarnings(issue.body, day, rows);
  fs.mkdirSync(folder, { recursive: true });
  fs.writeFileSync(
    path.join(folder, "pipeline-report.json"),
    `${JSON.stringify({ reportVersion: 1, ...about, calls, numbers }, null, 2)}\n`,
  );
  fs.writeFileSync(
    path.join(folder, "second-warnings"),
    second.map((line) => `${line}\n`).join(""),
  );
  console.log(summary(about, rows));
  writeIssue(issue.number, withLine(issue.body, day, weekLine(day, rows)));
}

try {
  main();
} catch (error) {
  console.error(`pipeline-report: ${error.message}`);
  process.exitCode = 2;
}
