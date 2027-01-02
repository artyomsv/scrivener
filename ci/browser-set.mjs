#!/usr/bin/env node
// The job browser-set runs the browser tests in two parts (part 11, section 4.3). This says which part runs
// which files, and proves that each test ran in exactly one part. It starts from the list of Playwright of all
// tests with the tags @pr and @serial, so a test that no part ran is found too.
//
//   node ci/browser-set.mjs files <part>    prints a pattern for Playwright for each folder of the part
//   node ci/browser-set.mjs workers [part]  prints how many tests with @pr run at the same time
//   node ci/browser-set.mjs record <part> <folder>
//                                           after the tests: prints "part-<part>=<JSON>", the names of all tests
//                                           and the numbers of those that ran. The folder has the reports of
//                                           ci/browser-set.sh: all.json is the list, the others are runs
//   node ci/browser-set.mjs time <folder> <seconds> [part]
//                                           writes the time of the set into the summary of the job, and a
//                                           warning when a part of a pull request is above or near its limit
//   node ci/browser-set.mjs compare         reads PART_1 and PART_2 with this JSON, or both with "off": the
//                                           job had no work
//
// Exit code 0: good. 1: a test did not run exactly once, or a part is empty. 2: it cannot be read.

import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

const LIST = "ci/browser-set.parts";
const TESTS = "e2e/tests";
// The parts of the job in images.yml. Part 1 has no row in the list: it runs the rest.
const PARTS = ["1", "2"];
/**
 * Part 11, section 7.6: the limit of each part, with the start of the stack. Each one
 * leaves room for the other steps of its job in 12 minutes, and part 1 has the marker search.
 */
export const MAX_SECONDS = { 1: 285, 2: 450 };
/** From here on there is a warning before the limit is reached. */
export const NEAR = 0.9;

/**
 * Part 11, section 7.3: three for a part, measured on a machine with 4 cores. A fourth one leaves no free core.
 * All tests on one machine, as in the full run, are not measured with three, and a release needs this run.
 */
export const workersOf = (part) => (part ? 3 : 2);

/** The part of each folder in the list. */
export function readParts(text) {
  const rows = text
    .split(/\r?\n/)
    .filter((row) => row !== "" && !row.startsWith("#"))
    .map((row) => row.split(" "));
  const good = ([name, part, ...more]) =>
    /^[a-z][A-Za-z]*$/.test(name) &&
    PARTS.indexOf(part) > 0 &&
    more.length === 0;
  if (rows.length === 0 || !rows.every(good)) {
    throw new Error(`${LIST} has a bad row or none`);
  }
  const names = rows.map(([name]) => name);
  const twice = names.find((name, i) => names.indexOf(name) !== i);
  if (twice) throw new Error(`${LIST} names ${twice} twice`);
  return new Map(rows);
}

/** What Playwright runs in this part: folders, and files that are in no folder. */
export function patternsOf(part, entries, parts) {
  const missing = [...parts.keys()].find(
    (name) => !entries.some((entry) => entry.folder && entry.name === name),
  );
  if (missing)
    throw new Error(
      `${LIST} names ${missing}, and ${TESTS} has no such folder`,
    );
  return entries
    .filter(({ name }) => (parts.get(name) ?? "1") === part)
    .map(({ name, folder }) =>
      folder ? `tests/${name}/` : `tests/${name.replaceAll(".", "\\.")}$`,
    );
}

/** The names of the tests in a report of Playwright as JSON. With "ran" only those that ran. */
export function namesIn(report, ran) {
  const names = [];
  const visit = (suite, titles) => {
    for (const spec of suite.specs ?? []) {
      for (const test of spec.tests) {
        if (ran && (test.status === "skipped" || test.results.length === 0))
          continue;
        names.push(
          [`${test.projectName} ${spec.file}`, ...titles, spec.title].join(
            " › ",
          ),
        );
      }
    }
    for (const inner of suite.suites ?? [])
      visit(inner, [...titles, inner.title]);
  };
  // The first suite is the file.
  for (const file of report.suites) visit(file, []);
  return names;
}

export function record(list, runs) {
  const all = namesIn(list, false).sort();
  const ran = runs
    .flatMap((run) => namesIn(run, true))
    .map((name) => {
      const number = all.indexOf(name);
      if (number < 0)
        throw new Error(
          `"${name}" ran, but it is not in the list of all tests`,
        );
      return number;
    });
  return { all, ran };
}

/** What is wrong, one text for each fault. */
export function compare(parts) {
  const faults = [];
  parts.forEach(({ ran }, i) => {
    if (ran.length === 0) faults.push(`part ${i + 1} ran no test`);
  });
  const [{ all }] = parts;
  if (all.length === 0) faults.push("the list of all tests is empty");
  if (new Set(all).size !== all.length)
    faults.push("two tests have the same name");
  if (parts.some((part) => part.all.join("\n") !== all.join("\n"))) {
    faults.push("the parts did not see the same tests");
    return faults; // The numbers of one part mean nothing in the other one.
  }
  all.forEach((name, number) => {
    const places = parts.flatMap(({ ran }, i) =>
      ran.filter((one) => one === number).map(() => i + 1),
    );
    if (places.length === 0) faults.push(`"${name}" ran in no part`);
    if (places.length > 1)
      faults.push(
        `"${name}" ran more than once, in the parts ${places.join(" and ")}`,
      );
  });
  return faults;
}

const clock = (seconds) =>
  `${Math.floor(seconds / 60)}:${String(Math.round(seconds) % 60).padStart(2, "0")}`;

/** One line for the summary, and a warning or none. The full run has no part and no limit here. */
export function timeOf(report, seconds, part) {
  const tests = namesIn(report, true).length;
  const own = clock(Math.floor(report.stats.duration / 1000));
  const name = part ? `Part ${part} of the browser set` : "The browser set";
  const max = part ? MAX_SECONDS[part] : Infinity;
  const limit = part ? ` of max ${clock(max)}` : "";
  const fault = seconds > max ? "is above" : "is near";
  return {
    line: `${name}: ${tests} tests with @pr in ${own}, with the start of the stack ${clock(seconds)}${limit}`,
    warning:
      seconds > max * NEAR
        ? `${name} ${fault} its limit: ${clock(seconds)} of ${clock(max)} (part 11, section 7.6)`
        : undefined,
  };
}

function writeTime(folder, seconds, part) {
  const report = readJson(path.join(folder, "pr.json"));
  const { line, warning } = timeOf(report, seconds, part);
  console.log(line);
  const summary = process.env.GITHUB_STEP_SUMMARY;
  if (summary) fs.appendFileSync(summary, `- ${line}\n`);
  if (warning) console.log(`::warning title=Time::${warning}`);
  return 0;
}

const readJson = (file) => JSON.parse(fs.readFileSync(file, "utf8"));

function compareParts() {
  const values = PARTS.map((number) => {
    const name = `PART_${number}`;
    if (!process.env[name])
      throw new Error(`${name} is empty, so this part has no result`);
    return process.env[name];
  });
  if (values.every((value) => value === "off")) {
    console.log("ok   the browser tests had no work");
    return 0;
  }
  if (values.includes("off")) throw new Error("only one part had work");
  const parts = values.map((value) => JSON.parse(value));
  const faults = compare(parts);
  for (const fault of faults) console.log(`RED  ${fault}`);
  parts.forEach(({ ran }, i) =>
    console.log(`part ${i + 1}: ${ran.length} tests`),
  );
  if (faults.length > 0) return 1;
  console.log(
    `ok   each browser test ran in exactly one part, ${parts[0].all.length} tests`,
  );
  return 0;
}

function main([command, part, ...more]) {
  if (command === "compare" && part === undefined) return compareParts();
  if (command === "workers" && more.length === 0) {
    if (part === undefined || PARTS.includes(part)) {
      console.log(workersOf(part));
      return 0;
    }
  }
  if (command === "time" && /^\d+$/.test(more[0] ?? "") && more.length <= 2) {
    const [seconds, number] = more;
    if (number === undefined || PARTS.includes(number))
      return writeTime(part, Number(seconds), number);
  }
  if (!PARTS.includes(part))
    throw new Error("wrong words, see the head of this file");
  if (command === "files" && more.length === 0) {
    const entries = fs
      .readdirSync(TESTS, { withFileTypes: true })
      .filter(({ name }) => !name.startsWith("."))
      .map((entry) => ({ name: entry.name, folder: entry.isDirectory() }));
    const parts = readParts(fs.readFileSync(LIST, "utf8"));
    console.log(patternsOf(part, entries, parts).join("\n"));
    return 0;
  }
  if (command === "record" && more.length === 1) {
    const runs = fs
      .readdirSync(more[0])
      .filter((name) => name.endsWith(".json") && name !== "all.json");
    const result = record(
      readJson(path.join(more[0], "all.json")),
      runs.map((name) => readJson(path.join(more[0], name))),
    );
    console.log(`part-${part}=${JSON.stringify(result)}`);
    return result.ran.length > 0 ? 0 : 1;
  }
  throw new Error("wrong words, see the head of this file");
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  try {
    process.exitCode = main(process.argv.slice(2));
  } catch (error) {
    console.error(`browser-set: ${error.message}`);
    process.exitCode = 2;
  }
}
