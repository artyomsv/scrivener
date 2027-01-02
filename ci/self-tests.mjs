#!/usr/bin/env node
// Checks that no self-test is lost: the tests of our own scripts and tools (part 11, section 4.1).
//
//   node ci/self-tests.mjs
//
// 1. Each file ci/test-*.sh, ci/*.test.mjs and tools/*/test/*.test.mjs is in exactly one job of all
//    workflows. Without a job, another script in ci/ or ci/local-parts.list must start it.
// 2. A job "self-tests-..." of ci.yml runs when one of its tests changes, or a file in ci/ or tools/ that
//    the test names or imports, also through another script. ci/changes.sh answers, so its table
//    ci/changes.paths decides.
//    What a test reads elsewhere is not checked. For this there are rows by hand and the night run.
// 3. Each test-*.sh that makes a Git repository reads ci/quiet-git.sh. Else Git can still write into the
//    repository when the test deletes it.
//
// It reads the layout that Prettier writes, see ci/format.sh.
// Exit code 0: good. 1: findings. 2: it found no tests or no jobs, so it checked nothing.
import { spawnSync } from "node:child_process";
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

const PREFIX = "self-tests-";
const SCANS = "ci/test-scans.sh";
const QUIET = "quiet-git.sh";
const WORKFLOWS = ".github/workflows";

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "..");
const read = (file) => fs.readFileSync(path.join(root, file), "utf8");
const exists = (file) => fs.existsSync(path.join(root, file));
const isFolder = (file) => fs.statSync(path.join(root, file)).isDirectory();
const list = (folder) =>
  exists(folder)
    ? fs.readdirSync(path.join(root, folder)).map((name) => `${folder}/${name}`)
    : [];
/** The lines that are no comment, for a script, a workflow or a list. */
const code = (file) =>
  read(file)
    .split(/\r?\n/)
    .filter((line) => !/^\s*(#|\/\/|\/?\*)/.test(line));

const wordsOf = (file) =>
  code(file)
    .join("\n")
    .split(/[\s"'/;]+/);

function findTests() {
  return [
    ...list("ci").filter((file) =>
      /^ci\/(test-.*\.sh|.*\.test\.mjs)$/.test(file),
    ),
    ...list("tools")
      .flatMap((tool) => list(`${tool}/test`))
      .filter((file) => file.endsWith(".test.mjs")),
  ].sort();
}

/** The tests that these lines start. One "*" stands for each file name, as in a shell. */
function testsIn(lines, tests) {
  const words = lines.join("\n").match(/(ci|tools)\/[\w./*-]+/g) ?? [];
  const found = new Set();
  for (const word of words) {
    const [start, end] = word.split("*");
    for (const test of tests) {
      const middle = test.slice(start.length, test.length - (end ?? "").length);
      const fits =
        end === undefined
          ? test === word
          : test.startsWith(start) &&
            test.endsWith(end) &&
            !middle.includes("/");
      if (fits) found.add(test);
    }
  }
  return [...found];
}

/** Each job of all workflows: its name with the file, and the tests that it starts. */
function findJobs(tests) {
  const jobs = [];
  for (const file of list(WORKFLOWS).filter((name) => name.endsWith(".yml"))) {
    let inside = false;
    let lines;
    for (const line of code(file).map((text) => text.replace(/ #.*/, ""))) {
      if (/^\S/.test(line)) inside = line.startsWith("jobs:");
      const name = inside && /^ {2}([\w-]+):/.exec(line)?.[1];
      if (name)
        jobs.push({ file: path.basename(file), name, lines: (lines = []) });
      else if (inside) lines?.push(line);
    }
  }
  return jobs.map((job) => ({ ...job, tests: testsIn(job.lines, tests) }));
}

/** A script in ci/ or the list of local-init names this test. */
function isStartedByScript(test) {
  const name = path.basename(test);
  // It names each test without "test-" and ".sh".
  const short = name.slice("test-".length, -".sh".length);
  if (exists(SCANS) && wordsOf(SCANS).includes(short)) return true;
  return [
    ...list("ci").filter((file) => file.endsWith(".sh")),
    "ci/local-parts.list",
  ]
    .filter((file) => file !== test && exists(file))
    .some((file) => wordsOf(file).includes(name));
}

const makesRepository = (test) =>
  test.endsWith(".sh") &&
  code(test).some((line) => /\bgit\b[^|;&]*\s(init|clone)\b/.test(line));

/** The files in ci/ and tools/ that a test needs: itself, what it names, and what it imports. */
function filesOf(test) {
  const files = new Set([test]);
  for (const file of files) {
    if (isFolder(file) || !/\.(mjs|sh)$/.test(file)) continue;
    const folder = path.posix.dirname(file);
    for (const line of code(file)) {
      // A script can hold the text of another file, with imports that are not its own.
      const imported =
        file.endsWith(".mjs") &&
        /^(?:import|\}) .*?"(\.[^"]+)"/.exec(line)?.[1];
      if (imported) files.add(path.posix.join(folder, imported));
      if (!isTestCode(file)) continue;
      for (const word of line
        .replace(/\$\{?\w+\}?\//g, "")
        .match(/\w[\w.-]*(\/\w[\w.-]*)*/g) ?? []) {
        if (/^(ci|tools)\/./.test(word) && exists(word)) files.add(word);
        else if (word.includes(".") && exists(`ci/${word}`))
          files.add(`ci/${word}`);
      }
    }
  }
  return [...files].filter((file) => /^(ci|tools)\//.test(file));
}

/** Only a test and its helpers name files that they read. A tool names files of the product. */
function isTestCode(file) {
  return /^ci\/|\/test\//.test(file);
}

const names = new Map();
/** The names that are on when this file changes. */
function namesFor(file) {
  if (!names.has(file)) {
    const input = isFolder(file) ? `${file}/TEST` : file;
    const answer = spawnSync(
      "bash",
      [
        path.join(root, "ci/changes.sh").replaceAll("\\", "/"),
        "files",
        "pull_request",
      ],
      { input, encoding: "utf8" },
    );
    if (answer.status !== 0)
      stop(`ci/changes.sh has no answer: ${answer.stderr}`);
    names.set(
      file,
      [...answer.stdout.matchAll(/^(.*)=true$/gm)].map(([, name]) => name),
    );
  }
  return names.get(file);
}

function stop(text) {
  console.error(`self-tests: ${text}`);
  process.exit(2);
}

const tests = findTests();
const jobs = findJobs(tests);
const own = jobs.filter(({ name }) => name.startsWith(PREFIX));
if (tests.length === 0) stop("no self-test found");
if (own.length === 0) stop(`no job "${PREFIX}..." found`);

const findings = [];
for (const test of tests) {
  const places = jobs.filter((job) => job.tests.includes(test));
  const shown = places.map(({ file, name }) => `${file}: ${name}`).join(", ");
  if (places.length > 1)
    findings.push(`${test} is in more than one job: ${shown}`);
  if (places.length === 0 && !isStartedByScript(test))
    findings.push(`${test} is in no job`);
  if (makesRepository(test) && !wordsOf(test).includes(QUIET))
    findings.push(`${test} makes a repository without ci/${QUIET}`);
}
for (const job of own) {
  if (job.tests.length === 0)
    findings.push(`the job ${job.name} has no self-test`);
  const files = new Set(job.tests.flatMap(filesOf));
  for (const file of [...files].sort()) {
    if (!namesFor(file).includes(job.name)) {
      findings.push(
        `a change of ${file} does not start ${job.name} (ci/changes.paths)`,
      );
    }
  }
}
for (const finding of findings) console.log(`RED  ${finding}`);
if (findings.length > 0) process.exit(1);
console.log(
  `ok   ${tests.length} self-tests, and ${own.length} jobs that start for each of their files`,
);
