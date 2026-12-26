// Calculates the numbers of part 11, section 14. Only pure functions: ci/pipeline-report.mjs reads
// the answers of GitHub and writes the result.
//
// No function here gets a name of a person, a branch or a title. A number without data is null in
// the JSON file and "-" in a text, never 0.

const MINUTE = 60_000;
const DAY = 24 * 60 * MINUTE;
const NONE = "-";
const MAX_LINES = 52;
const RED = ["failure", "timed_out", "startup_failure"];

/** The smallest value that is not below this part of all values. */
export function percentile(values, percent) {
  if (values.length === 0) return null;
  const sorted = [...values].sort((a, b) => a - b);
  return sorted[Math.max(1, Math.ceil((percent * sorted.length) / 100)) - 1];
}

function minutes(from, to) {
  const result = (Date.parse(to) - Date.parse(from)) / MINUTE;
  if (Number.isNaN(result)) throw new Error("a time of GitHub is wrong");
  return Math.max(0, result);
}

/**
 * The jobs that had a runner and ended. A repeated run also lists the jobs that did not run again.
 * They are copies with the old times, so they end before they were made.
 */
export function realJobs(jobs) {
  return jobs.filter(
    (job) =>
      job.runner_id > 0 &&
      job.completed_at &&
      Date.parse(job.completed_at) >= Date.parse(job.created_at),
  );
}

/** GitHub makes a job when the jobs before it are done, so this holds only the wait. */
export const waitOf = (job) => minutes(job.created_at, job.started_at);
export const workOf = (job) => minutes(job.started_at, job.completed_at);

/** The key of a job in the workflow file. A job of a matrix has its values behind the name. */
function keyOf(name, workflow) {
  const found = Object.entries(workflow).find(([key, job]) => {
    const title = job.name ?? key;
    return name === title || name.startsWith(`${title} (`);
  });
  return found ? found[0] : name;
}

/** The time until the gate ends when each job gets its runner at once. */
export function workUntil(gate, jobs, workflow) {
  const work = new Map();
  for (const job of realJobs(jobs)) {
    const key = keyOf(job.name, workflow);
    work.set(key, Math.max(work.get(key) ?? 0, workOf(job)));
  }
  const ends = new Map();
  const endOf = (key, needs) => {
    if (!ends.has(key)) {
      const before = needs.map((need) => endOf(need, needsOf(need)));
      ends.set(key, (work.get(key) ?? 0) + Math.max(0, ...before));
    }
    return ends.get(key);
  };
  const needsOf = (key) => workflow[key]?.needs ?? [];
  // A gate needs each job of its workflow (section 3, rule 4), also one that the file has no more.
  const last = keyOf(gate, workflow);
  return endOf(
    last,
    [...work.keys()].filter((key) => key !== last),
  );
}

/**
 * The time of one commit until its last required check, with and without the queue. Only the first
 * attempt: before a repeat, a person thinks. null: a check is missing or was cancelled.
 */
export function checkTimes(runs, required, workflows) {
  const starts = [];
  const ends = [];
  const works = [];
  for (const { name, workflow } of required) {
    const [newest] = runs
      .filter((run) => run.workflow === workflow)
      .sort((a, b) => b.id - a.id);
    const jobs = newest?.jobs.filter((job) => job.run_attempt === 1) ?? [];
    const gate = jobs.find((job) => job.name === name);
    if (!["success", "failure"].includes(gate?.conclusion)) return null;
    starts.push(newest.created);
    ends.push(gate.completed_at);
    works.push(workUntil(name, jobs, workflows[workflow]));
  }
  if (works.length === 0) return null;
  const total = minutes(starts.sort()[0], ends.sort().at(-1));
  return { total, work: Math.max(...works) };
}

/** The runs with the same value under this key. */
export function groups(runs, key) {
  const result = new Map();
  for (const run of runs) {
    result.set(run[key], [...(result.get(run[key]) ?? []), run]);
  }
  return [...result.values()];
}

/** Red, and green later with the same commit. The reason stands only in the log. */
function redWithoutChange(run) {
  return (
    run.result === "success" &&
    realJobs(run.jobs).some(
      (job) => job.run_attempt < run.attempt && RED.includes(job.conclusion),
    )
  );
}

function times(code, label, values, limit, percent) {
  const p50 = percentile(values, 50);
  const p90 = percentile(values, 90);
  const measured = percent === 50 ? p50 : p90;
  return {
    code,
    label,
    values: { p50, p90, count: values.length },
    text: p50 === null ? NONE : `${p50.toFixed(1)} / ${p90.toFixed(1)} min`,
    limit: limit ? `p${percent} over ${limit} min` : NONE,
    warning: p50 === null || !limit ? null : measured > limit,
  };
}

function share(code, label, parts, percent, limit) {
  const known = parts.filter((part) => part.all > 0);
  const over = known.filter((part) => part.found * 100 > part.all * percent);
  return {
    code,
    label,
    values: known.length === 0 ? null : known,
    text:
      known
        .map(({ name, found, all }) =>
          `${name ?? ""} ${found} of ${all}`.trim(),
        )
        .join(", ") || NONE,
    limit,
    warning: known.length === 0 ? null : over.length > 0,
  };
}

function one(code, label, value, text, limit, warning) {
  return value === null
    ? { code, label, values: null, text: NONE, limit, warning: null }
    : { code, label, values: value, text, limit, warning };
}

const notYet = (code, label, limit) => one(code, label, null, NONE, limit);

/**
 * All rows of section 14, in its order.
 *
 *   runs        each ended run of the week: id, workflow, event, commit, unit, created, attempt, result
 *   sample      the runs with their jobs. All runs of a pull request, which is one unit, or none
 *   repeated    the runs with an attempt above 1, with their jobs. null when some were not read
 *   workflows   for each file its jobs: name and needs
 *   required    the required checks: name and workflow
 *   cache       bytes and count
 *   quarantine  the end dates, or null without a file
 */
export function calculate(input) {
  const { runs, sample, repeated, workflows, required, cache, today } = input;
  const pulls = sample.filter((run) => run.event === "pull_request");
  const commits = groups(pulls, "commit");
  const checks = commits
    .map((commit) => checkTimes(commit, required, workflows))
    .filter((time) => time !== null);
  // Before E35-06 the workflow only tests on master and makes no candidate.
  const makesCandidates = "candidate" in (workflows["images.yml"] ?? {});
  const candidates = runs.filter(
    (run) =>
      makesCandidates && run.workflow === "images.yml" && run.event === "push",
  );
  const toCandidate = sample
    .filter((run) => candidates.some(({ id }) => id === run.id))
    .flatMap((run) =>
      run.jobs
        .filter((job) => job.run_attempt === 1 && job.name === "candidate")
        .filter((job) => job.conclusion === "success")
        .map((job) => minutes(run.created, job.completed_at)),
    );
  const spent = groups(pulls, "unit")
    .map((unit) => realJobs(unit.flatMap((run) => run.jobs)).map(workOf))
    .filter((work) => work.length > 0)
    .map((work) => work.reduce((sum, value) => sum + value, 0));
  const jobCounts = commits
    .map((commit) => realJobs(commit.flatMap((run) => run.jobs)))
    .map((jobs) => jobs.filter((job) => job.run_attempt === 1).length)
    .filter((count) => count > 0);
  const normalJobs = percentile(jobCounts, 50);
  // A start by hand must not hide a red night.
  const nights = runs
    .filter((run) => run.workflow === "nightly.yml" && run.event === "schedule")
    .sort((a, b) => (a.created < b.created ? 1 : -1));
  const green = nights.findIndex((run) => run.result === "success");
  const redNights = green < 0 ? nights.length : green;
  const newestGreen = nights[green]?.created.slice(0, 10) ?? null;
  const ends = input.quarantine && [...input.quarantine].sort();

  return [
    times(
      "checks-total",
      "Pull request to the last required check, with the queue",
      checks.map(({ total }) => total),
    ),
    times(
      "checks-work",
      "Pull request to the last required check, only the work",
      checks.map(({ work }) => work),
      15,
      90,
    ),
    times(
      "runner-wait",
      "Wait for a runner, per job",
      sample.flatMap((run) => realJobs(run.jobs).map(waitOf)),
      5,
      90,
    ),
    times("candidate", "Merge to candidate", toCandidate, 12, 50),
    notYet(
      "release",
      "Tag to published release, without the approval",
      "over 5 min",
    ),
    share(
      "repeats",
      "Runs with an attempt above 1",
      Object.keys(workflows).map((name) => {
        const own = runs.filter((run) => run.workflow === name);
        const found = own.filter((run) => run.attempt > 1).length;
        return { name, found, all: own.length };
      }),
      5,
      "more than 5 of 100 in one workflow",
    ),
    times("runner-minutes", "Runner minutes per pull request", spent),
    one(
      "jobs",
      "Jobs per commit of a pull request, p50",
      normalJobs,
      `${normalJobs}`,
      "more than 14",
      normalJobs > 14,
    ),
    notYet(
      "image-steps",
      "Time of each step in images gate",
      "over its budget",
    ),
    share(
      "red-without-change",
      "Red runs that a repeat of the same commit made green",
      repeated === null
        ? []
        : [
            {
              found: repeated.filter(redWithoutChange).length,
              all: runs.length,
            },
          ],
      5,
      "more than 5 of 100",
    ),
    one(
      "full-run",
      "Full runs red in a row",
      nights.length === 0 ? null : { red: redNights, newestGreen },
      `${redNights}, ${newestGreen ? `the newest green one is of ${newestGreen}` : "no green one in this week"}`,
      "3 in a row",
      redNights >= 3,
    ),
    one(
      "quarantine",
      "Tests in quarantine",
      ends && { count: ends.length, firstEnd: ends[0] ?? null },
      `${ends?.length}${ends?.length ? `, the first ends on ${ends[0]}` : ""}`,
      "an entry after its date",
      ends?.some((end) => end < today),
    ),
    one(
      "cache",
      "Cache of the repository",
      cache,
      `${Math.round(cache.bytes / 1e6)} MB in ${cache.count} caches`,
      "over 7000 MB",
      cache.bytes > 7e9,
    ),
    notYet(
      "image-size",
      "Compressed size of each image",
      "docproc over 1200 MB, or one image 20 of 100 larger than last week",
    ),
    share(
      "no-candidate",
      "Commits on master without a candidate",
      [
        {
          found: candidates.filter((run) => run.result !== "success").length,
          all: candidates.length,
        },
      ],
      20,
      "more than 1 in 5",
    ),
  ];
}

/** The table for the job summary. */
export function summary({ from, to, runs, sampled, jobs }, rows) {
  const state = { true: "warning", false: "ok", null: NONE };
  return [
    "### Pipeline report",
    "",
    `${from} to ${to}, ${runs} runs. The times come from ${jobs} jobs of ${sampled} of them.`,
    "Two times are p50 / p90. A dash: there is no number yet.",
    "",
    "| Number | Value | Warning when | State |",
    "|---|---|---|---|",
    ...rows.map(
      (row) =>
        `| ${row.label} | ${row.text} | ${row.limit} | ${state[row.warning]} |`,
    ),
    "",
  ].join("\n");
}

const LINE =
  /^- (\d{4}-\d{2}-\d{2}): [A-Za-z0-9 .,:/-]{1,400}\. Warnings: ([a-z, -]+)$/;

/** One week in the issue. The next week reads the warnings from it. */
export function weekLine(day, rows) {
  const text = (code) => rows.find((row) => row.code === code).text;
  const warnings = rows.filter((row) => row.warning).map((row) => row.code);
  const line =
    `- ${day}: checks ${text("checks-total")}, only the work ${text("checks-work")}, ` +
    `wait per job ${text("runner-wait")}, ` +
    `runner time per pull request ${text("runner-minutes")}, ` +
    `red without a change ${text("red-without-change")}, ` +
    `cache ${text("cache")}. Warnings: ${warnings.join(", ") || "none"}`;
  if (!LINE.test(line)) throw new Error("the line holds a wrong character");
  return line;
}

/** The lines of the issue with the new one first. A second report of the same day replaces the first. */
export function withLine(body, day, line) {
  const old = body
    .split(/\r?\n/)
    .filter((text) => LINE.test(text) && !text.startsWith(`- ${day}: `));
  return [line, ...old].slice(0, MAX_LINES);
}

/**
 * The warnings that the report of the week before also had, as lines for ci/watch-issue.sh. GitHub
 * can start a schedule late, so the week before is 5 to 10 days ago.
 */
export function secondWarnings(body, day, rows) {
  const before = new Set();
  for (const line of body.split(/\r?\n/)) {
    const [, date, codes] = LINE.exec(line) ?? [];
    const age = (Date.parse(day) - Date.parse(date)) / DAY;
    if (age >= 5 && age <= 10) {
      codes.split(", ").forEach((code) => before.add(code));
    }
  }
  return rows
    .filter((row) => row.warning && before.has(row.code))
    .map((row) => `${row.label}: ${row.text}. Warning when: ${row.limit}`);
}
