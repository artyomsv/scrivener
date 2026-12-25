// T-OPS-14: the schema of release.json refuses each other form.

import assert from "node:assert/strict";
import fs from "node:fs";
import path from "node:path";
import { test } from "node:test";
import { REPOSITORY } from "../../changelog/test/kit.mjs";
import { findProblems } from "../schema.mjs";
import { CHART, makeProduct, release, write } from "./kit.mjs";

const SCHEMA = JSON.parse(
  fs.readFileSync(
    path.join(REPOSITORY, "deploy/release/release-v1.schema.json"),
    "utf8",
  ),
);

/** A good file in which no list is empty, so each rule meets a value. */
function makeGood() {
  const { root } = makeProduct({
    [CHART]: '{ "required": ["test", "secrets"] }\n',
    "pack-test/src/main/java/TEST.java": 'new PackInfo("test", "0.0.1")\n',
  });
  release(root, "0.0.1");
  return write(root, "0.0.1");
}
const GOOD = makeGood();
const isObject = (value) => value !== null && typeof value === "object";

/** Each place of the file that "choose" takes: its path as a list of keys. */
function places(value, choose, place = []) {
  const own = choose(value) ? [place] : [];
  if (!isObject(value)) return own;
  const parts = Object.keys(value).flatMap((key) =>
    places(value[key], choose, [...place, key]),
  );
  return [...own, ...parts];
}

/** A copy of the good file. "change" gets the object that holds the last key of the place. */
function changed(place, change) {
  const box = { file: structuredClone(GOOD) };
  const keys = ["file", ...place];
  const last = keys.pop();
  const parent = keys.reduce((value, key) => value[key], box);
  change(parent, last);
  return box.file;
}

function isWrong(place, change) {
  const problems = findProblems(SCHEMA, changed(place, change));
  assert.notEqual(problems.length, 0, place.join("."));
  assert.doesNotMatch(problems.join("\n"), /CANARY/);
}

test("a written file is right, and no list of it is empty", () => {
  assert.deepEqual(findProblems(SCHEMA, GOOD), []);
  const empty = (value) => Array.isArray(value) && value.length === 0;
  assert.deepEqual(places(GOOD, empty), []);
});

const objects = places(GOOD, (one) => isObject(one) && !Array.isArray(one));

test("an unknown field is refused in each object", () => {
  assert.ok(objects.length > 10);
  for (const place of objects) {
    isWrong(place, (parent, key) => (parent[key].CANARY = 0));
  }
});

test("a missing field is refused in each object", () => {
  for (const place of objects) {
    const object = place.reduce((value, key) => value[key], GOOD);
    for (const name of Object.keys(object)) {
      isWrong([...place, name], (parent, key) => delete parent[key]);
    }
  }
});

test("no text can hold a secret or the address of a system", () => {
  const texts = places(GOOD, (value) => typeof value === "string");
  assert.ok(texts.length > 20);
  const planted = ["CANARY+/secret==", "https://CANARY.invalid", "CANARY:5432"];
  for (const place of texts) {
    for (const text of planted) {
      isWrong(place, (parent, key) => (parent[key] = text));
    }
  }
});

test("a tag, a short ID and other wrong values are refused", () => {
  const cases = [
    ["manifestVersion", 2],
    ["product", "test"],
    ["version", "0.1"],
    ["version", "v0.0.1"],
    ["commit", "a".repeat(40)],
    ["imageCommit", "A".repeat(64)],
    ["createdAt", "1970-01-01"],
    ["platform", "linux/arm64"],
    ["images", []],
    ["images.0.digest", "latest"],
    ["images.0.digest", "a".repeat(64)],
    ["images.0.repository", "ghcr.io/test/test-a:latest"],
    ["images.0.repository", "registry.invalid/test-a"],
    ["images.0.sbom", "../test-a.cdx.json"],
    ["foreignImages.0.digest", "sha256:0"],
    ["foreignImages.0.repository", "docker.io/library/test-db:0"],
    ["chart.file", "TEST.tgz"],
    ["chart.sha256", "0"],
    ["files.0.name", "TEST.sh"],
    ["database.schemaBefore", -1],
    ["database.schemaAfter", "1"],
    ["database.oldestAppSchema", 0.5],
    ["database.emptyDatabaseOnly", 0],
    ["formats.backup.writes", null],
    ["packs.0.version", "TEST"],
    ["upgrade.from", ""],
    ["upgrade.kinds", []],
    ["upgrade.kinds", ["none", "config"]],
    ["upgrade.kinds", ["config", "config"]],
    ["upgrade.kinds", ["TEST"]],
    ["upgrade.wayBack", "none"],
    ["upgrade.newRequiredValues.0", "a".repeat(101)],
    ["upgrade.newRequiredSecrets", ["test", "test"]],
    ["proof.fullRun", 2 ** 60],
  ];
  for (const [place, value] of cases) {
    isWrong(place.split("."), (parent, key) => (parent[key] = value));
  }
  for (const file of [null, [], 0, "CANARY"]) {
    assert.notEqual(findProblems(SCHEMA, file).length, 0);
  }
});

test("a rule that the check does not know is an error", () => {
  const cases = [
    { maximum: 1 },
    { properties: { test: { format: "date" } } },
    { additionalProperties: { type: "string" }, properties: {} },
    { $ref: "#/$defs/test" },
    { type: "number" },
  ];
  for (const schema of cases) {
    assert.throws(() => findProblems(schema, { test: 0 }));
  }
});
