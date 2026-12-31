#!/usr/bin/env node
// The job java-services runs the test classes in three parts (part 11, section 4.1). This proves that each
// class ran in exactly one of them. It starts from the compiled classes, so a class that no part ran is
// found too.
//
//   node ci/java-services.mjs record <part>   after the tests: prints "part-<part>=<JSON>", the compiled
//                                             test classes and those with a result
//   node ci/java-services.mjs compare         reads PART_1, PART_2 and PART_3 with this JSON
//
// Exit code 0: good. 1: a class did not run exactly once, or a part is empty. 2: it cannot be read.

import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

const LIST = "ci/java-services.parts";
// The parts of the job in ci.yml. Part 1 has no row in the list: it runs the rest.
const PARTS = ["1", "2", "3"];
const SERVICE = "vault-service";
const PACKAGE = "docvault.service";
const TASK = "testServices";

const ABSTRACT = 0x0400;
const INTERFACE = 0x0200;
// Bytes after the tag of each entry in the constant pool of a class file. Tag 1 is a text.
const CONSTANT_BYTES = {
  3: 4,
  4: 4,
  5: 8,
  6: 8,
  7: 2,
  8: 2,
  9: 4,
  10: 4,
  11: 4,
  12: 4,
  15: 3,
  16: 2,
  17: 4,
  18: 4,
  19: 2,
  20: 2,
};
const TEST_MARK =
  /^Lorg\/junit\/jupiter\/(api\/(Test|RepeatedTest|TestFactory|TestTemplate)|params\/Parameterized(Test|Class));$/;

/** The name of a class file, and if JUnit finds a test in it. */
export function readClass(bytes) {
  if (bytes.length < 10 || bytes.readUInt32BE(0) !== 0xcafebabe) {
    throw new Error("this is no class file");
  }
  const texts = [];
  const classes = [];
  let marked = false;
  let at = 10;
  for (let i = 1; i < bytes.readUInt16BE(8); i++) {
    const tag = bytes[at];
    if (tag === 1) {
      const length = bytes.readUInt16BE(at + 1);
      texts[i] = bytes.toString("utf8", at + 3, at + 3 + length);
      marked ||= TEST_MARK.test(texts[i]);
      at += 3 + length;
      continue;
    }
    if (CONSTANT_BYTES[tag] === undefined)
      throw new Error("a class file has an unknown part");
    if (tag === 7) classes[i] = bytes.readUInt16BE(at + 1);
    at += 1 + CONSTANT_BYTES[tag];
    if (tag === 5 || tag === 6) i++; // It takes two numbers.
  }
  const name = texts[classes[bytes.readUInt16BE(at + 2)]].replaceAll("/", ".");
  const real = (bytes.readUInt16BE(at) & (ABSTRACT | INTERFACE)) === 0;
  // The tests of a class can all come from its parent, so the name counts too. A class inside another
  // one can be a helper with such a name.
  const named = name.endsWith("Test") && !name.includes("$");
  return { name, test: real && (marked || named) };
}

function filesBelow(folder, end) {
  return fs
    .readdirSync(folder, { recursive: true })
    .filter((file) => file.endsWith(end))
    .map((file) => path.join(folder, file));
}

/** The class of a report of Gradle and the number of its tests without the skipped ones. */
export function readReport(xml) {
  const suite = /<testsuite name="([^"]+)" tests="(\d+)" skipped="(\d+)"/.exec(
    xml,
  );
  if (!suite) throw new Error("a report has no test suite");
  return { name: suite[1], tests: Number(suite[2]) - Number(suite[3]) };
}

/** The modules whose tests start containers. */
export function serviceModules(root) {
  return fs.readdirSync(root).filter((module) => {
    const file = path.join(root, module, "build.gradle.kts");
    return (
      fs.existsSync(file) &&
      /^testTier \{ services\(\) \}$/m.test(fs.readFileSync(file, "utf8"))
    );
  });
}

export function record(root) {
  const modules = {};
  for (const module of serviceModules(root)) {
    const classes = path.join(root, module, "build/classes/java/test");
    if (!fs.existsSync(classes)) continue; // This part did not build it.
    const results = path.join(root, module, "build/test-results", TASK);
    const compiled = filesBelow(classes, ".class").map((file) =>
      readClass(fs.readFileSync(file)),
    );
    const reports = fs.existsSync(results) ? filesBelow(results, ".xml") : [];
    modules[module] = {
      compiled: compiled
        .filter(({ test }) => test)
        .map(({ name }) => name)
        .sort(),
      ran: Object.fromEntries(
        reports
          .map((file) => readReport(fs.readFileSync(file, "utf8")))
          .map(({ name, tests }) => [name, tests]),
      ),
    };
  }
  return modules;
}

const testsOf = (part) =>
  Object.values(part)
    .flatMap(({ ran }) => Object.values(ran))
    .reduce((sum, tests) => sum + tests, 0);

/**
 * What is wrong, one text for each fault.
 *
 * @param {object[]} parts the results of "record" of all parts
 * @param {string[]} modules those that must be there
 * @param {string[]} packages those of the list
 */
export function compare(parts, modules, packages) {
  const faults = [];
  parts.forEach((part, i) => {
    if (testsOf(part) === 0) faults.push(`part ${i + 1} ran no test`);
  });
  for (const module of modules) {
    const lists = parts.flatMap((part) =>
      part[module] ? [part[module].compiled] : [],
    );
    const compiled = new Set(lists.flat());
    if (compiled.size === 0)
      faults.push(`${module} has no compiled test class`);
    if (lists.some((list) => list.length !== compiled.size)) {
      faults.push(`${module}: the parts did not compile the same classes`);
    }
    const ran = parts.map((part) => part[module]?.ran ?? {});
    for (const name of new Set([...compiled, ...ran.flatMap(Object.keys)])) {
      const places = ran.flatMap((classes, i) =>
        classes[name] > 0 ? [i + 1] : [],
      );
      if (!compiled.has(name))
        faults.push(
          `${name} ran, but it is no compiled test class of ${module}`,
        );
      if (places.length === 0) faults.push(`${name} ran in no part`);
      if (places.length > 1)
        faults.push(`${name} ran in the parts ${places.join(" and ")}`);
    }
  }
  const service = parts.flatMap((part) => part[SERVICE]?.compiled ?? []);
  for (const name of packages) {
    if (!service.some((one) => one.startsWith(`${PACKAGE}.${name}.`))) {
      faults.push(
        `${LIST} names ${name}, and there is no test class in this package`,
      );
    }
  }
  return faults;
}

/** The packages of the list. Each one has one part, and part 1 is not in the list. */
export function readPackages(text) {
  const rows = text
    .split(/\r?\n/)
    .filter((row) => row !== "" && !row.startsWith("#"))
    .map((row) => row.split(" "));
  const good = ([name, part, ...more]) =>
    /^[a-z]+$/.test(name) && PARTS.indexOf(part) > 0 && more.length === 0;
  if (rows.length === 0 || !rows.every(good)) {
    throw new Error(`${LIST} has a bad row or none`);
  }
  const names = rows.map(([name]) => name);
  const twice = names.find((name, i) => names.indexOf(name) !== i);
  if (twice) throw new Error(`${LIST} names ${twice} twice`);
  return names;
}

function main([command, part, ...more]) {
  if (command === "record" && PARTS.includes(part) && more.length === 0) {
    const modules = record(".");
    console.log(`part-${part}=${JSON.stringify(modules)}`);
    return testsOf(modules) > 0 ? 0 : 1;
  }
  if (command !== "compare" || part !== undefined)
    throw new Error("wrong words, see the head of this file");
  const parts = PARTS.map((number) => {
    const name = `PART_${number}`;
    if (!process.env[name])
      throw new Error(`${name} is empty, so this part has no result`);
    return JSON.parse(process.env[name]);
  });
  const faults = compare(
    parts,
    serviceModules("."),
    readPackages(fs.readFileSync(LIST, "utf8")),
  );
  for (const fault of faults) console.log(`RED  ${fault}`);
  parts.forEach((one, i) => {
    const classes = Object.values(one).flatMap(({ ran }) => Object.keys(ran));
    console.log(
      `part ${i + 1}: ${classes.length} classes, ${testsOf(one)} tests`,
    );
  });
  if (faults.length > 0) return 1;
  console.log(
    `ok   each test class ran in exactly one part, ${parts.reduce((sum, one) => sum + testsOf(one), 0)} tests`,
  );
  return 0;
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  try {
    process.exitCode = main(process.argv.slice(2));
  } catch (error) {
    console.error(`java-services: ${error.message}`);
    process.exitCode = 2;
  }
}
