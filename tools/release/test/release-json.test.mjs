// T-OPS-14: each field of release.json comes from its source, and a wrong input gives no file.

import assert from "node:assert/strict";
import { createHash } from "node:crypto";
import fs from "node:fs";
import path from "node:path";
import { test } from "node:test";
import { commit, runGit } from "../../changelog/test/kit.mjs";
import {
  ageOf,
  CHART,
  CONTRACT,
  digest,
  isRefused,
  makeCandidate,
  makeFolder,
  makeProduct,
  makeRealProduct,
  MIGRATIONS,
  PASSED,
  realOptions,
  release,
  releaseFiles,
  runWriter,
  write,
} from "./kit.mjs";

const NO_HASH = "0".repeat(64);
const sha256 = (text) => createHash("sha256").update(text).digest("hex");
const fragment = (upgrade) => `---\nupgrade: ${upgrade}\n---\n- TEST\n`;
const packInfo = (id, version) =>
  `class TestPack { PackInfo info = new PackInfo(\n    "${id}", "${version}", "TEST"); }\n`;
const PACK = "pack-test/src/main/java/TestPack.java";

/** The release.json of a second release with these changes, as a dry run. */
function second(files, before = {}, ...options) {
  const { root } = makeProduct(before);
  release(root, "0.0.1");
  release(root, "0.1.0", files, ...options);
  return write(root, "0.1.0");
}

/** The answer of a dry run for a first release with these files. */
function first(files) {
  const { root } = makeProduct(files);
  release(root, "0.0.1");
  return runWriter(root, "write", "0.0.1", "--dry-run");
}

/** The answer for a real release with a changed candidate or other files. */
function real(changes, files) {
  const { root, start } = makeProduct();
  release(root, "0.0.1");
  const candidate = makeCandidate(start, changes);
  const options = realOptions("0.0.1", candidate, files);
  return runWriter(root, "write", "0.0.1", ...options);
}

test("the first release as a dry run", () => {
  const { root } = makeProduct();
  const id = release(root, "0.0.1");
  const { createdAt, ...rest } = write(root, "0.0.1");
  assert.ok(Math.abs(Date.now() - Date.parse(createdAt)) < 600_000);
  const image = (name) => ({
    name,
    repository: `ghcr.io/artyomsv/docvault/${name}`,
    digest: `sha256:${NO_HASH}`,
    sbom: `${name}.cdx.json`,
  });
  const files = Object.keys(releaseFiles("0.0.1")).sort();
  assert.deepEqual(rest, {
    manifestVersion: 1,
    product: "docvault",
    version: "0.0.1",
    commit: id,
    imageCommit: id,
    platform: "linux/amd64",
    images: [image("test-a"), image("test-b")],
    foreignImages: [
      {
        name: "test-db",
        repository: "docker.io/library/test-db",
        digest: digest("1"),
      },
    ],
    chart: { file: "docvault-0.0.1.tgz", version: "0.0.1", sha256: NO_HASH },
    files: files.map((name) => ({ name, sha256: NO_HASH })),
    database: {
      schemaBefore: 0,
      schemaAfter: 1,
      oldestAppSchema: 1,
      emptyDatabaseOnly: false,
    },
    formats: {
      lockedRecords: [],
      backup: { writes: 0, reads: 0 },
      jobContract: { writes: 1, reads: 1 },
    },
    packs: [],
    upgrade: {
      from: "0.0.0",
      kinds: ["none"],
      wayBack: "restore",
      newRequiredValues: [],
      newRequiredSecrets: [],
    },
    proof: { candidateRun: 0, fullRun: 0 },
  });
});

test("a real release takes digests, commit, run and hashes from its inputs", () => {
  const { root, start } = makeProduct();
  const id = release(root, "0.0.1");
  const options = realOptions("0.0.1", makeCandidate(start));
  const found = write(root, "0.0.1", ...options);
  assert.equal(found.commit, id);
  assert.equal(found.imageCommit, start);
  assert.match(start, /^[0-9a-f]{64}$/);
  assert.deepEqual(
    found.images.map((image) => [image.name, image.digest]),
    [
      ["test-a", digest("a")],
      ["test-b", digest("b")],
    ],
  );
  assert.deepEqual(found.proof, { candidateRun: 7, fullRun: 8 });
  assert.equal(found.chart.sha256, sha256("TEST-chart"));
  const wanted = Object.entries(releaseFiles("0.0.1"));
  assert.deepEqual(
    found.files,
    wanted.map(([name, text]) => ({ name, sha256: sha256(text) })),
  );
});

test("the same input gives the same bytes but createdAt, and the file passes the check", () => {
  const { root, start } = makeProduct();
  release(root, "0.0.1");
  const options = realOptions("0.0.1", makeCandidate(start));
  const texts = [1, 2].map(() => {
    const { code, out } = runWriter(root, "write", "0.0.1", ...options);
    assert.equal(code, 0, out);
    return out;
  });
  const [a, b] = texts.map((text) => {
    assert.equal(text.match(/^ {2}"createdAt": ".*",$/gm).length, 1);
    return text.replace(/^ {2}"createdAt": ".*",$/m, "");
  });
  assert.equal(a, b);
  const folder = makeFolder({
    "good.json": texts[0],
    "bad.json": JSON.stringify({ ...JSON.parse(texts[0]), CANARY: 0 }),
  });
  const check = (file) => runWriter(root, "check", path.join(folder, file));
  assert.equal(check("good.json").code, 0);
  isRefused(check("bad.json"), /release\.json: 1 unknown fields/);
});

test("the sources of this repository can be read", () => {
  const { root } = makeRealProduct();
  release(root, "0.0.1");
  const found = write(root, "0.0.1");
  const count = fs.readdirSync(path.join(root, MIGRATIONS)).length;
  assert.equal(found.database.schemaAfter, count);
  assert.ok(found.database.oldestAppSchema >= 3);
  assert.ok(found.images.some(({ name }) => name === "vault-service"));
  const foreign = found.foreignImages.map(({ name }) => name);
  assert.ok(foreign.includes("postgres"));
  assert.ok(!foreign.includes("semgrep"));
  assert.ok(found.formats.jobContract.writes >= 1);
});

test("database: a release without a new migration", () => {
  const { database, upgrade } = second({});
  assert.deepEqual(database, {
    schemaBefore: 1,
    schemaAfter: 1,
    oldestAppSchema: 1,
    emptyDatabaseOnly: false,
  });
  assert.equal(upgrade.wayBack, "previous-images");
  assert.equal(upgrade.from, "0.0.1");
});

test("database: only additions keep the way back to the last images", () => {
  const { database, upgrade } = second({
    [`${MIGRATIONS}/V2__test_b.sql`]: "CREATE SCHEMA test;\n",
    [`${MIGRATIONS}/V10__test_c.sql`]: "CREATE TABLE test.a (b text);\n",
  });
  assert.deepEqual(database, {
    schemaBefore: 1,
    schemaAfter: 10,
    oldestAppSchema: 1,
    emptyDatabaseOnly: false,
  });
  assert.equal(upgrade.wayBack, "previous-images");
});

test("database: a migration that breaks older versions gives the class restore", () => {
  const { database, upgrade } = second({
    [`${MIGRATIONS}/V2__test_b.sql`]: `DROP TABLE test.a;\n${ageOf(2)}`,
    [`${MIGRATIONS}/V10__test_c.sql`]: "CREATE SCHEMA test;\n",
  });
  assert.deepEqual(database, {
    schemaBefore: 1,
    schemaAfter: 10,
    oldestAppSchema: 2,
    emptyDatabaseOnly: false,
  });
  assert.equal(upgrade.wayBack, "restore");
});

test("database: a changed, renamed or deleted old migration needs an empty database", () => {
  const old = `${MIGRATIONS}/V2__test_b.sql`;
  const cases = [
    { [old]: "CREATE SCHEMA test_b;\n" },
    { [old]: null, [`${MIGRATIONS}/V2__test_z.sql`]: "CREATE SCHEMA test;\n" },
    { [old]: null },
  ];
  for (const files of cases) {
    const found = second(files, { [old]: "CREATE SCHEMA test;\n" });
    assert.equal(found.database.emptyDatabaseOnly, true);
    assert.equal(found.upgrade.wayBack, "restore");
  }
});

test("database: a wrong Flyway file is refused", () => {
  const cases = [
    [{ [`${MIGRATIONS}/V01__test_b.sql`]: "" }, /the name of a Flyway file/],
    [{ [`${MIGRATIONS}/TEST.sql`]: "" }, /the name of a Flyway file/],
    [{ [`${MIGRATIONS}/V1__test_b.sql`]: "" }, /a number used twice/],
    [{ [`${MIGRATIONS}/V1__test_a.sql`]: null }, /no Flyway file/],
    [{ [`${MIGRATIONS}/V1__test_a.sql`]: "SELECT 0;\n" }, /no file makes/],
    [{ [`${MIGRATIONS}/V2__test_b.sql`]: "SELECT 0;\n" }, /must replace/],
  ];
  for (const [files, reason] of cases) isRefused(first(files), reason);

  const { root } = makeProduct({ [`${MIGRATIONS}/V3__test_c.sql`]: "" });
  release(root, "0.0.1");
  release(root, "0.1.0", { [`${MIGRATIONS}/V2__test_b.sql`]: "" });
  const late = runWriter(root, "write", "0.1.0", "--dry-run");
  isRefused(late, /a new file is older than the last one/);
});

test("formats: each number comes from its source, and a new one gives restore", () => {
  const cases = [
    ["jobContract", 2, { [`${CONTRACT}/v2/TEST.schema.json`]: "{}\n" }],
    ["backup", 1, { "deploy/ops/backup.sh": "# TEST\nbackup_format=1\n" }],
  ];
  for (const [name, number, files] of cases) {
    const { formats, upgrade } = second(files);
    assert.deepEqual(formats[name], { writes: number, reads: number });
    assert.equal(upgrade.wayBack, "restore", name);
  }
});

test("formats: a new version of one record type gives restore, also below the highest number", () => {
  const before = {
    "testdata/formats/test_a/v1.bin": "TEST",
    "testdata/formats/test_a/v2.bin": "TEST",
    "testdata/formats/test_b/v1.bin": "TEST",
  };
  const files = { "testdata/formats/test_b/v2.bin": "TEST" };
  const { formats, upgrade } = second(files, before);
  assert.deepEqual(formats.lockedRecords, [
    { type: "test_a", writes: 2, reads: 2 },
    { type: "test_b", writes: 2, reads: 2 },
  ]);
  assert.equal(upgrade.wayBack, "restore");
  const type = { "testdata/formats/test_c/v1.bin": "TEST" };
  assert.equal(second(type, before).upgrade.wayBack, "restore");
  assert.equal(second({}, before).upgrade.wayBack, "previous-images");
});

test("formats: a source without a number is refused", () => {
  const cases = [
    [{ [`${CONTRACT}/v1/TEST.schema.json`]: null }, /contract\/: no version/],
    [{ "testdata/formats/test_a/TEST.bin": "" }, /the name of a format sample/],
    [{ "testdata/formats/README.md": null }, /the folder is gone/],
    [{ "deploy/ops/backup.sh": "# TEST\n" }, /not one line backup_format/],
  ];
  for (const [files, reason] of cases) isRefused(first(files), reason);
});

test("packs: ID and version come from the PackInfo of each pack", () => {
  const api = "pack-api/src/main/java/TEST.java";
  const files = { [PACK]: packInfo("test-pack", "1970.0"), [api]: "TEST\n" };
  const { packs } = second(files);
  assert.deepEqual(packs, [{ id: "test-pack", version: "1970.0" }]);
  isRefused(first({ [PACK]: "class TestPack {}\n" }), /not one PackInfo/);
  isRefused(first({ [PACK]: packInfo("test-pack", "CANARY") }), /packs\[0\]/);
});

test("upgrade.kinds joins the entry with the late fragments", () => {
  const { root } = makeProduct();
  const files = { "changelog.d/internal-TEST.md": fragment("format") };
  release(root, "0.1.0", files);
  assert.deepEqual(write(root, "0.1.0").upgrade.kinds, ["format"]);
  const late = { "changelog.d/internal-TEST-2.md": fragment("config") };
  commit(root, late);
  assert.deepEqual(write(root, "0.1.0").upgrade.kinds, ["config", "format"]);
});

test("upgrade.wayBack: a person can only choose a stricter class", () => {
  const choose = (name) => ["--way-back", name, "--reason", "TEST"];
  const migration = { [`${MIGRATIONS}/V2__test_b.sql`]: ageOf(2) };
  const cases = [
    [{}, "restore", "restore"],
    [{}, "forward-only", "forward-only"],
    [migration, "restore", "restore"],
    [migration, "forward-only", "forward-only"],
  ];
  for (const [files, chosen, wanted] of cases) {
    const { upgrade } = second(files, {}, ...choose(chosen));
    assert.equal(upgrade.wayBack, wanted);
  }
});

test("upgrade: only the names of new required values and secrets", () => {
  const chart = (required, secrets, more = {}) =>
    JSON.stringify({
      required,
      properties: {
        host: { type: "string", default: "CANARY.invalid" },
        test: { required: ["size"], properties: { size: { const: "CANARY" } } },
        secrets: { required: secrets, properties: {} },
      },
      ...more,
    });
  const before = { [CHART]: chart(["host"], ["dbApp"]) };
  const files = { [CHART]: chart(["host", "other"], ["dbApp", "s3App"]) };
  const { upgrade } = second(files, before);
  assert.deepEqual(upgrade.newRequiredValues, ["other"]);
  assert.deepEqual(upgrade.newRequiredSecrets, ["secrets.s3App"]);
  const all = first(before);
  assert.equal(all.code, 0, all.out);
  assert.doesNotMatch(all.out, /CANARY/);
  assert.deepEqual(JSON.parse(all.out).upgrade.newRequiredValues, [
    "host",
    "test.size",
  ]);
  const place = { properties: { secrets: { required: ["s3App"] } } };
  const more = { then: { required: ["other"] }, else: place };
  const some = { [CHART]: chart(["host"], ["dbApp"], more) };
  const sometimes = second(some, before).upgrade;
  assert.deepEqual(sometimes.newRequiredValues, ["other"]);
  assert.deepEqual(sometimes.newRequiredSecrets, ["secrets.s3App"]);
});

test("images: a source without an image is refused", () => {
  const bake = { "deploy/images/docker-bake.hcl": "# TEST\n" };
  isRefused(first(bake), /no group "default"/);
  const stack = { "deploy/local/compose.yml": "services: {}\n" };
  isRefused(first(stack), /no stack uses an image/);
  const image = `docker.io/test/test-other@${digest("3")}`;
  const other = {
    "deploy/local/TEST-compose.yml": `services:\n  test:\n    image: ${image}\n`,
  };
  isRefused(first(other), /a stack uses an image that has no row/);
  const row = `test-db 0 docker.io/library/test-db:0@${digest("1")}\n`;
  const tag = { "deploy/images.lock": row };
  isRefused(first(tag), /foreignImages\[0\]\.repository: breaks the rule pat/);
});

test("a wrong candidate is refused", () => {
  const image = (name, value) => ({ name, digest: value });
  const b = image("test-b", digest("b"));
  const cases = [
    [{ candidateVersion: 2 }, /unknown candidateVersion/],
    [{ commit: "a".repeat(40) }, /no full commit ID/],
    [{ commit: "a".repeat(64) }, /is not in this release/],
    [{ run: 0 }, /has no run/],
    [{ checks: { ...PASSED, scan: "CANARY" } }, /has not passed/],
    [{ checks: { ...PASSED, other: "CANARY" } }, /has not passed/],
    [{ checks: { ...PASSED, browser: undefined } }, /has not passed/],
    [{ checks: {} }, /has not passed/],
    [{ images: [b] }, /not exactly the images/],
    [{ images: [b, b] }, /not exactly the images/],
    [{ images: [image("test-a", "CANARY:0"), b] }, /images\[0\]\.digest/],
    [{ images: [image("test-a"), b] }, /images\[0\]\.digest/],
  ];
  for (const [changes, reason] of cases) isRefused(real(changes), reason);
});

test("the folder holds exactly the files of the release", () => {
  const files = releaseFiles("0.0.1");
  const more = { ...files, "CANARY.txt": "TEST" };
  isRefused(real({}, more), /exactly these files/);
  delete files["smoke.sh"];
  isRefused(real({}, files), /exactly these files/);
});

test("only the newest version of a clean commit gets a file", () => {
  const { root } = makeProduct();
  release(root, "0.0.1");
  release(root, "0.0.2");
  const dry = (version) => runWriter(root, "write", version, "--dry-run");
  isRefused(dry("0.0.1"), /the newest version in releases\.json is another/);
  runGit(root, "tag", "--delete", "v0.0.1");
  assert.equal(dry("0.0.2").code, 2);
  fs.writeFileSync(path.join(root, "TEST.txt"), "TEST");
  isRefused(dry("0.0.2"), /not committed/);
});

test("without --dry-run each option is needed", () => {
  const { root, start } = makeProduct();
  release(root, "0.0.1");
  const options = realOptions("0.0.1", makeCandidate(start));
  for (const at of [0, 2, 4]) {
    const some = options.toSpliced(at, 2);
    assert.equal(runWriter(root, "write", "0.0.1", ...some).code, 2);
  }
  const zero = options.with(3, "0");
  assert.equal(runWriter(root, "write", "0.0.1", ...zero).code, 2);
  assert.equal(runWriter(root, "TEST", "0.0.1").code, 2);
  assert.equal(runWriter(root).code, 2);
});
