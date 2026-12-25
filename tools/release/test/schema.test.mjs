// T-OPS-14: the schema of release.json refuses each other form.

import assert from "node:assert/strict";
import fs from "node:fs";
import path from "node:path";
import { test } from "node:test";
import { REPOSITORY } from "../../changelog/test/kit.mjs";
import { findProblems } from "../schema.mjs";
import {
  GOOD,
  missingFields,
  OBJECTS,
  places,
  TEXTS,
  unknownFields,
  wrongTexts,
  wrongValues,
} from "./wrong-files.mjs";

const SCHEMA = JSON.parse(
  fs.readFileSync(
    path.join(REPOSITORY, "deploy/release/release-v1.schema.json"),
    "utf8",
  ),
);

function areWrong(files) {
  for (const { place, file } of files) {
    const problems = findProblems(SCHEMA, file);
    assert.notEqual(problems.length, 0, place);
    assert.doesNotMatch(problems.join("\n"), /CANARY/);
  }
}

test("the sample for the chart is a right file", () => {
  const sample = path.join(REPOSITORY, "ci/chart-release.json");
  const file = JSON.parse(fs.readFileSync(sample, "utf8"));
  assert.deepEqual(findProblems(SCHEMA, file), []);
});

test("a written file is right, and no list of it is empty", () => {
  assert.deepEqual(findProblems(SCHEMA, GOOD), []);
  const empty = (value) => Array.isArray(value) && value.length === 0;
  assert.deepEqual(places(GOOD, empty), []);
});

test("an unknown field is refused in each object", () => {
  assert.ok(OBJECTS.length > 10);
  areWrong(unknownFields());
});

test("a missing field is refused in each object", () => {
  areWrong(missingFields());
});

test("no text can hold a secret or the address of a system", () => {
  assert.ok(TEXTS.length > 20);
  areWrong(wrongTexts());
});

test("a tag, a short ID and other wrong values are refused", () => {
  areWrong(wrongValues());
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
