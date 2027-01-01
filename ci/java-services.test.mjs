// Tests ci/java-services.mjs with small TEST classes and planted faults.

import assert from "node:assert/strict";
import { spawnSync } from "node:child_process";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { test } from "node:test";
import { fileURLToPath } from "node:url";
import {
  compare,
  readClass,
  readPackages,
  readReport,
  record,
  serviceModules,
} from "./java-services.mjs";

const JUNIT_TEST = "Lorg/junit/jupiter/api/Test;";

/** The start of a class file, as far as the script reads it. */
function classFile(name, { access = 0x20, texts = [] } = {}) {
  const text = (value) => {
    const bytes = Buffer.from(value);
    return Buffer.concat([
      Buffer.from([1, bytes.length >> 8, bytes.length & 255]),
      bytes,
    ]);
  };
  // 1: the name, 2: the class, 3 and 4: one long number, then the other texts
  const long = Buffer.from([5, 0, 0, 0, 0, 0, 0, 0, 1]);
  const pool = [
    text(name.replaceAll(".", "/")),
    Buffer.from([7, 0, 1]),
    long,
    ...texts.map(text),
  ];
  return Buffer.concat([
    Buffer.from([0xca, 0xfe, 0xba, 0xbe, 0, 0, 0, 69, 0, 5 + texts.length]),
    ...pool,
    Buffer.from([access >> 8, access & 255, 0, 2]),
  ]);
}

const report = (name, tests, skipped = 0) =>
  `<?xml version="1.0"?>\n<testsuite name="${name}" tests="${tests}" skipped="${skipped}" failures="0">`;

const MODULES = ["TEST-small", "vault-service"];
const A = "docvault.service.db.ATest";
const B = "docvault.service.account.BTest";
const C = "docvault.service.ops.CTest";
const SMALL = "docvault.small.CTest";
const good = () => [
  {
    "TEST-small": { compiled: [SMALL], ran: { [SMALL]: 1 } },
    "vault-service": { compiled: [A, B, C], ran: { [A]: 2 } },
  },
  { "vault-service": { compiled: [A, B, C], ran: { [B]: 3 } } },
  { "vault-service": { compiled: [A, B, C], ran: { [C]: 4 } } },
];

function faultsAfter(change, packages = ["account"]) {
  const parts = good();
  change(parts);
  return compare(parts, MODULES, packages);
}

test("each class in one part is good", () => {
  assert.deepEqual(
    faultsAfter(() => {}),
    [],
  );
});

test("planted fault: a class in no part", () => {
  const name = "docvault.service.db.DTest";
  const faults = faultsAfter((parts) =>
    parts.forEach((part) => (part["vault-service"].compiled = [A, B, C, name])),
  );
  assert.deepEqual(faults, [`${name} ran in no part`]);
});

test("planted fault: a class with only skipped tests", () => {
  const faults = faultsAfter(
    (parts) => (parts[0]["TEST-small"].ran[SMALL] = 0),
  );
  assert.deepEqual(faults, [`${SMALL} ran in no part`]);
});

test("planted fault: a class in two parts, for each two of them", () => {
  for (const [name, part, message] of [
    [A, 1, "1 and 2"],
    [A, 2, "1 and 3"],
    [C, 1, "2 and 3"],
  ]) {
    const faults = faultsAfter(
      (parts) => (parts[part]["vault-service"].ran[name] = 2),
    );
    assert.deepEqual(faults, [`${name} ran in the parts ${message}`]);
  }
});

test("planted fault: a class that only the reports know", () => {
  const name = "docvault.service.db.DTest";
  const faults = faultsAfter(
    (parts) => (parts[0]["vault-service"].ran[name] = 1),
  );
  assert.deepEqual(faults, [
    `${name} ran, but it is no compiled test class of vault-service`,
  ]);
});

test("planted fault: a part without a test", () => {
  for (const [part, name] of [
    [1, B],
    [2, C],
  ]) {
    const faults = faultsAfter(
      (parts) => (parts[part]["vault-service"].ran = {}),
    );
    assert.deepEqual(faults, [
      `part ${part + 1} ran no test`,
      `${name} ran in no part`,
    ]);
  }
});

test("planted fault: a module that no part built", () => {
  const faults = faultsAfter((parts) => delete parts[0]["TEST-small"]);
  assert.deepEqual(faults, ["TEST-small has no compiled test class"]);
});

test("planted fault: a part that compiled fewer classes", () => {
  const faults = faultsAfter(
    (parts) => (parts[1]["vault-service"].compiled = [B]),
  );
  assert.deepEqual(faults, [
    "vault-service: the parts did not compile the same classes",
  ]);
});

test("planted fault: a package in the list that does not exist", () => {
  const faults = faultsAfter(() => {}, ["account", "acc"]);
  assert.deepEqual(faults, [
    "ci/java-services.parts names acc, and there is no test class in this package",
  ]);
});

test("a class file gives its name, and if it has tests", () => {
  const marked = { texts: ["TEST", JUNIT_TEST] };
  assert.deepEqual(readClass(classFile("a.B", marked)), {
    name: "a.B",
    test: true,
  });
  assert.deepEqual(readClass(classFile("a.BTest")), {
    name: "a.BTest",
    test: true,
  });
  assert.deepEqual(readClass(classFile("a.B$C", marked)), {
    name: "a.B$C",
    test: true,
  });
  assert.equal(
    readClass(classFile("a.B", { texts: [`${JUNIT_TEST}x`] })).test,
    false,
  );
  assert.equal(
    readClass(classFile("a.BTest", { access: 0x0420, ...marked })).test,
    false,
  );
  assert.throws(() => readClass(Buffer.from("TEST-content")), /no class file/);
});

test("a class inside another one is a test only with the mark of JUnit", () => {
  const marked = { texts: [JUNIT_TEST] };
  assert.equal(readClass(classFile("a.BTest$EndOfTest")).test, false);
  assert.equal(readClass(classFile("a.BTest$EndOfTest", marked)).test, true);
});

test("a report gives its class and the tests that ran", () => {
  assert.deepEqual(readReport(report(A, 5, 2)), { name: A, tests: 3 });
  assert.throws(() => readReport("<testsuites/>"), /no test suite/);
});

test("the list needs good rows", () => {
  assert.deepEqual(readPackages("# TEST\n\naccount 2\r\njob 3\n"), [
    "account",
    "job",
  ]);
  assert.throws(() => readPackages("# TEST\n"), /bad row or none/);
  // Part 1 runs the rest, and there is no part 4.
  for (const row of ["account", "account db", "account 1", "account 4"]) {
    assert.throws(() => readPackages(`${row}\n`), /bad row or none/);
  }
  assert.throws(
    () => readPackages("account 2\njob 2\naccount 3\n"),
    /names account twice/,
  );
});

test("the list of this repository is good", () => {
  const list = fs.readFileSync(
    new URL("java-services.parts", import.meta.url),
    "utf8",
  );
  assert.ok(readPackages(list).includes("db"));
});

test("planted fault: a part that did not say what ran", () => {
  const script = fileURLToPath(new URL("java-services.mjs", import.meta.url));
  const { status, stderr } = spawnSync(process.execPath, [script, "compare"], {
    env: { PART_1: "{}", PART_2: "{}" },
    encoding: "utf8",
  });
  assert.equal(status, 2);
  assert.match(stderr, /PART_3 is empty/);
});

test("the folders of a build give the compiled classes and the reports", (t) => {
  const root = fs.mkdtempSync(path.join(os.tmpdir(), "java-services-"));
  t.after(() => fs.rmSync(root, { recursive: true }));
  const put = (file, content) => {
    fs.mkdirSync(path.dirname(path.join(root, file)), { recursive: true });
    fs.writeFileSync(path.join(root, file), content);
  };
  put("a/build.gradle.kts", "testTier { services() }\n");
  put("b/build.gradle.kts", "testTier { services() }\n");
  put("c/build.gradle.kts", "testTier { fast() }\n");
  put("a/build/classes/java/test/p/ATest.class", classFile("p.ATest"));
  put("a/build/classes/java/test/p/Help.class", classFile("p.Help"));
  put(
    "a/build/test-results/testServices/TEST-p.ATest.xml",
    report("p.ATest", 4),
  );
  assert.deepEqual(serviceModules(root), ["a", "b"]);
  assert.deepEqual(record(root), {
    a: { compiled: ["p.ATest"], ran: { "p.ATest": 4 } },
  });
});
