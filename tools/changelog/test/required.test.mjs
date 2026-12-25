// The gate compares the new fragments with the change (part 11, section 8.4).

import assert from "node:assert/strict";
import { test } from "node:test";
import { composeSecrets } from "../required.mjs";
import { commit, makeRepository, runTool } from "./kit.mjs";

const MIGRATION =
  "vault-service/src/main/resources/db/migration/V1__TEST_first.sql";
const ADDITION = "CREATE SCHEMA test;\n";
const SCHEMA = "deploy/helm/docvault/values.schema.json";
const COMPOSE = "deploy/local/compose.yml";
const FORMAT = "testdata/formats/TEST/v1.bin";
// Joined at run time: this file is in the first commit, and a name in it would be an old one.
const MOUNT = ["/run", "secrets"].join("/");
const compose = (...names) =>
  `services: {}\nsecrets:\n${names.map((name) => `  ${name}: {}\n`).join("")}`;
const schema = (required, inner = []) =>
  JSON.stringify({ required, properties: { web: { required: inner } } });

/** Runs the gate for these files together with a new fragment that has this upgrade. */
function gateOf(upgrade, files, before = {}) {
  const { root, start } = makeRepository(before);
  const text = `---\nheadline: TEST\nupgrade: ${upgrade}\n---\n- TEST\n`;
  const head = commit(root, { ...files, "changelog.d/fixed-TEST.md": text });
  return runTool(root, ["gate", "--base", start, "--head", head]);
}

function needs(upgrade, name, files, before) {
  const other = upgrade === "config" ? "migration, format" : "config";
  const wrong = gateOf(other, files, before);
  assert.equal(wrong.code, 1, wrong.out);
  assert.ok(wrong.out.includes(`"upgrade: ${upgrade}"`), wrong.out);
  assert.ok(wrong.out.includes(`  - ${name}\n`), wrong.out);
  const right = gateOf(upgrade, files, before);
  assert.equal(right.code, 0, right.out);
}

function needsNothing(files, before) {
  const { code, out } = gateOf("none", files, before);
  assert.equal(code, 0, out);
}

test("a Flyway file needs migration", () => {
  needs("migration", MIGRATION, { [MIGRATION]: ADDITION });
  const before = { [MIGRATION]: "TEST\n" };
  needs("migration", MIGRATION, { [MIGRATION]: ADDITION }, before);
  needsNothing({ "agent/src/test/resources/db/migration/V1__TEST.sql": "" });
});

test("a Flyway file that breaks older versions needs the word restore in the body", () => {
  const gateWith = (sql, body, other = "TEST") => {
    const { root, start } = makeRepository();
    const text = (upgrade, line) =>
      `---\nupgrade: ${upgrade}\n---\n- ${line}\n`;
    const files = {
      [MIGRATION]: sql,
      "changelog.d/internal-TEST.md": text("migration", body),
      "changelog.d/internal-TEST-2.md": text("config", other),
    };
    const head = commit(root, files);
    return runTool(root, ["gate", "--base", start, "--head", head]);
  };
  const drop = "DROP TABLE test;\n";
  const wrong = gateWith(drop, "TEST");
  assert.equal(wrong.code, 1, wrong.out);
  assert.match(wrong.out, /the way back is a restore/);
  assert.ok(wrong.out.includes(`  - ${MIGRATION}\n`), wrong.out);
  assert.equal(gateWith(drop, "TEST", "A restore.").code, 1);
  assert.equal(gateWith(drop, "Way back: restore.").code, 0);
  assert.equal(gateWith(ADDITION, "TEST").code, 0);
});

test("a none fragment does not replace migration", () => {
  const { root, start } = makeRepository();
  const files = { [MIGRATION]: ADDITION, "changelog.d/none-TEST.md": "TEST\n" };
  const head = commit(root, files);
  const { code, out } = runTool(root, [
    "gate",
    "--base",
    start,
    "--head",
    head,
  ]);
  assert.equal(code, 1, out);
  assert.match(out, /"upgrade: migration"/);
});

test("a new required value needs config", () => {
  const before = { [SCHEMA]: schema(["TEST-a"]) };
  const top = { [SCHEMA]: schema(["TEST-a", "TEST-b"]) };
  needs("config", `${SCHEMA}: TEST-b`, top, before);
  const inner = { [SCHEMA]: schema(["TEST-a"], ["TEST-c"]) };
  needs("config", `${SCHEMA}: properties/web/TEST-c`, inner, before);
  needs("config", `${SCHEMA}: TEST-a`, before);
});

test("a changed schema without a new required value needs nothing", () => {
  const before = { [SCHEMA]: schema(["TEST-a", "TEST-b"]) };
  needsNothing({ [SCHEMA]: schema(["TEST-b"]) }, before);
  // Here "required" is the name of a value.
  const named = { properties: { required: { type: "string" } } };
  needsNothing({ [SCHEMA]: JSON.stringify(named) });
});

test("a schema that is not JSON stops the gate", () => {
  const { code, out } = gateOf("config", { [SCHEMA]: "TEST" });
  assert.equal(code, 2, out);
  assert.match(out, /values\.schema\.json is not JSON/);
});

test("a new secret in a compose file needs config", () => {
  const before = { [COMPOSE]: compose("TEST_a") };
  const files = { [COMPOSE]: compose("TEST_a", "TEST_b") };
  needs("config", "secret TEST_b", files, before);
});

test("a new mounted secret needs config", () => {
  const text = `file: ${MOUNT}/TEST_a\n# See ${MOUNT}/TEST_b.\n`;
  const files = { "vault-service/src/main/resources/application.yml": text };
  needs("config", "secret TEST_a", files);
  needs("config", "secret TEST_b", files);
});

test("a secret with an old name needs nothing", () => {
  const before = { [COMPOSE]: compose("TEST_a", "TEST_b") };
  const files = {
    [COMPOSE]: compose("TEST_b"),
    "gateway/TEST.yml": `file: ${MOUNT}/TEST_a\n`,
    "docs/TEST.md": `${MOUNT}/TEST_c\n`,
    "agent/src/test/TEST.java": `${MOUNT}/TEST_d\n`,
  };
  needsNothing(files, before);
});

test("only the list at the top level holds names of secrets", () => {
  const text = [
    "services:",
    "  web:",
    "    secrets: [TEST_a]",
    "secrets: # TEST",
    "",
    "  # TEST_b:",
    "  TEST_c: { file: ./TEST }",
    '  "TEST_d":',
    "    file: ./TEST",
    "volumes:",
    "  TEST_e: {}",
  ].join("\n");
  assert.deepEqual(composeSecrets(text), ["TEST_c", "TEST_d"]);
});

test("a new format sample needs format", () => {
  needs("format", FORMAT, { [FORMAT]: "TEST\n" });
  needsNothing({ "testdata/formats/README.md": "TEST\n" });
  needsNothing({ [FORMAT]: null }, { [FORMAT]: "TEST\n" });
});
