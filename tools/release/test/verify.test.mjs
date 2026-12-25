// T-OPS-15: ci/release-verify.sh accepts a signed release and refuses each other one with its code.

import assert from "node:assert/strict";
import fs from "node:fs";
import path from "node:path";
import { test } from "node:test";
import {
  ageOf,
  makeCandidate,
  makeFolder,
  makeProduct,
  MIGRATIONS,
  realOptions,
  release,
  write,
} from "./kit.mjs";
import {
  isGood,
  isRefused,
  KEY,
  makeKey,
  makeRelease,
  makeRunning,
  renamed,
  sign,
  verify,
} from "./verify-kit.mjs";
import {
  GOOD as WITH_ALL_PARTS,
  missingFields,
  unknownFields,
  wrongTexts,
  wrongValues,
} from "./wrong-files.mjs";

const DROP = "ALTER TABLE vault.test DROP COLUMN test;\n";
const ADD = "ALTER TABLE vault.test ADD COLUMN test text;\n";
const sample = (type, number) => `testdata/formats/${type}/v${number}.bin`;

/** The release.json of releases one after the other: 0.1.0, 0.2.0 and so on. */
function writeReleases(before, ...changes) {
  const { root, start } = makeProduct(before);
  return changes.map((files, i) => {
    const version = `0.${i + 1}.0`;
    release(root, version, files);
    const options = realOptions(version, makeCandidate(start));
    return write(root, version, ...options);
  });
}
const [GOOD] = writeReleases({}, {});

/** The answer for an update from one release.json to another one. */
function update(from, to, ...options) {
  const running = ["--running", makeRunning(from), ...options];
  return verify(makeRelease(to), running);
}

/** The answer for a signed release.json with one change. */
function changed(change) {
  const manifest = structuredClone(GOOD);
  change(manifest);
  return verify(makeRelease(manifest, GOOD.version));
}

test("a signed release of the writer is good without Git, network or clone", () => {
  isGood(verify(makeRelease(GOOD)), "version 0.1.0");
});

test("another key and another purpose of the key are refused", () => {
  const folder = makeRelease(GOOD);
  const other = `${makeKey()}.pub`;
  isRefused(verify(folder, [], { key: other }), "signature_not_valid");
  sign(folder, makeKey());
  isRefused(verify(folder), "signature_not_valid");
  sign(folder, KEY, "TEST");
  isRefused(verify(folder), "signature_not_valid");
});

test("a changed byte of release.json is refused, before its form is read", () => {
  const folder = makeRelease(GOOD);
  const file = path.join(folder, "release.json");
  fs.appendFileSync(file, "\n");
  isRefused(verify(folder), "signature_not_valid");
  fs.writeFileSync(file, "CANARY");
  isRefused(verify(folder), "signature_not_valid");
  fs.writeFileSync(`${file}.sig`, "CANARY");
  isRefused(verify(folder), "signature_not_valid");
});

test("an unknown version of the form is refused", () => {
  for (const value of [2, 0, "1", null]) {
    const answer = changed((file) => (file.manifestVersion = value));
    isRefused(answer, "manifest_version_unknown");
  }
});

test("a tag instead of a digest is refused", () => {
  const answers = [
    changed(({ images }) => (images[0].digest = "latest")),
    changed(({ images }) => (images[1].repository += ":0")),
    changed(({ foreignImages }) => (foreignImages[0].digest = "sha256:0")),
    changed(({ foreignImages }) => delete foreignImages[0].digest),
  ];
  for (const answer of answers) isRefused(answer, "image_not_by_digest");
});

test("a commit ID that has not 64 characters is refused", () => {
  for (const name of ["commit", "imageCommit"]) {
    const answer = changed((file) => (file[name] = "a".repeat(40)));
    isRefused(answer, "commit_not_full", name);
  }
});

test("a run 0, as a dry run writes it, is refused", () => {
  for (const name of ["candidateRun", "fullRun"]) {
    const answer = changed(({ proof }) => (proof[name] = 0));
    isRefused(answer, "run_missing", name);
  }
});

test("a file whose parts do not agree is refused", () => {
  const answers = [
    changed(({ chart }) => (chart.sha256 = "0".repeat(64))),
    changed(({ chart }) => (chart.version = "0.0.9")),
    changed(({ images }) => (images[0].sbom = "test-z.cdx.json")),
    changed(({ images }) => (images[0].name = images[1].name)),
    changed(({ files }) => files.push({ ...files[0], sha256: "0".repeat(64) })),
    verify(makeRelease("CANARY\n", "0.1.0")),
    verify(makeRelease("", "0.1.0")),
    verify(makeRelease(`${JSON.stringify(GOOD)}\n{}\n`, "0.1.0")),
  ];
  for (const answer of answers) isRefused(answer, "form_not_valid");
});

test("the script refuses each form that the schema refuses", () => {
  const folder = makeRelease(renamed(GOOD, "9.0.0"));
  const running = (file) =>
    verify(folder, ["--running", makeRunning(file), "--way-back"]);
  // This control shows that a refusal below comes from the planted fault.
  isRefused(running(WITH_ALL_PARTS), "version_not_older");
  const files = [...unknownFields(), ...missingFields(), ...wrongTexts()];
  files.push(...wrongValues());
  assert.ok(files.length > 150);
  for (const { place, file } of files) {
    isRefused(running(file), "running_not_valid", place);
  }
});

test("a changed, a missing, an unknown file and a link are refused", () => {
  const names = GOOD.files.map(({ name }) => name);
  assert.equal(names.length, 4);
  for (const name of names) {
    const folder = makeRelease(GOOD);
    fs.appendFileSync(path.join(folder, name), "0");
    isRefused(verify(folder), "file_changed", name);
  }
  for (const name of [...names, "release.json", "release.json.sig"]) {
    const folder = makeRelease(GOOD);
    const file = path.join(folder, name);
    const elsewhere = path.join(makeRelease(GOOD), name);
    fs.rmSync(file);
    isRefused(verify(folder), "file_missing", name);
    fs.symlinkSync(elsewhere, file);
    isRefused(verify(folder), "file_missing", `a link for ${name}`);
  }
  for (const name of ["CANARY.txt", ".CANARY", "docvault-0.0.9.tgz"]) {
    const folder = makeRelease(GOOD);
    fs.writeFileSync(path.join(folder, name), "TEST");
    isRefused(verify(folder), "file_unknown", name);
  }
});

test("a version that is not greater needs --way-back, and only an older one can have it", () => {
  const at = (version) => renamed(GOOD, version);
  const cases = [
    ["0.1.0", "0.1.1", 1],
    ["0.9.0", "0.10.0", 1],
    ["0.9.9", "1.0.0", 1],
    ["0.1.0", "0.1.0", 0],
    ["0.2.0", "0.1.9", -1],
    ["0.10.0", "0.9.0", -1],
  ];
  for (const [from, to, order] of cases) {
    const lines = [`version ${to}`, "way_back restore"];
    const forward = update(at(from), at(to));
    if (order > 0) isGood(forward, ...lines);
    else isRefused(forward, "version_not_newer", `${from} to ${to}`);
    const back = update(at(from), at(to), "--way-back");
    if (order < 0) isGood(back, ...lines);
    else isRefused(back, "version_not_older", `${from} to ${to}`);
  }
});

test("a jump over a release with a removed column gives restore", () => {
  const [first, dropped, added, same] = writeReleases(
    {},
    {},
    { [`${MIGRATIONS}/V2__test_b.sql`]: DROP + ageOf(2) },
    { [`${MIGRATIONS}/V3__test_c.sql`]: ADD },
    {},
  );
  assert.equal(added.upgrade.wayBack, "previous-images");
  assert.equal(same.upgrade.wayBack, "previous-images");
  const cases = [
    [first, dropped, "restore"],
    [first, added, "restore"],
    [first, same, "restore"],
    [dropped, added, "previous-images"],
    [dropped, same, "previous-images"],
  ];
  for (const [from, to, wayBack] of cases) {
    const line = `way_back ${wayBack}`;
    isGood(update(from, to), `version ${to.version}`, line);
    const back = update(to, from, "--way-back");
    isGood(back, `version ${from.version}`, line);
  }
});

test("a jump over a release with a new format gives restore, also for one record type", () => {
  const before = {
    [sample("test_a", 1)]: "TEST",
    [sample("test_a", 2)]: "TEST",
    [sample("test_b", 1)]: "TEST",
  };
  const newer = { [sample("test_b", 2)]: "TEST" };
  const more = { [sample("test_c", 1)]: "TEST" };
  const [first, second, third, last] = writeReleases(
    before,
    {},
    newer,
    more,
    {},
  );
  assert.equal(last.upgrade.wayBack, "previous-images");
  isGood(update(first, last), "version 0.4.0", "way_back restore");
  isGood(update(second, last), "version 0.4.0", "way_back restore");
  isGood(update(third, last), "version 0.4.0", "way_back previous-images");
});

test("each format counts, and a version that can already read the new one is good", () => {
  const [from, to] = writeReleases({}, {}, {});
  for (const name of ["backup", "jobContract"]) {
    const newer = structuredClone(to);
    newer.formats[name] = { writes: 5, reads: 5 };
    isGood(update(from, newer), "version 0.2.0", "way_back restore");
    const ready = structuredClone(from);
    ready.formats[name].reads = 5;
    const line = "way_back previous-images";
    isGood(update(ready, newer), "version 0.2.0", line);
  }
});

test("a stricter class of the newer release stays", () => {
  const [from, to] = writeReleases({}, {}, {});
  for (const wayBack of ["restore", "forward-only"]) {
    const newer = structuredClone(to);
    newer.upgrade.wayBack = wayBack;
    isGood(update(from, newer), "version 0.2.0", `way_back ${wayBack}`);
  }
});

test("a wrong use is no answer about the release", () => {
  const folder = makeRelease(GOOD);
  const text = fs.readFileSync(`${KEY}.pub`, "utf8");
  const wrongKeys = ["", "CANARY\n", text + text, "ssh-rsa AAAA TEST\n"];
  const answers = [
    ...wrongKeys.map((key) => {
      const file = path.join(makeFolder({ "TEST.pub": key }), "TEST.pub");
      return verify(folder, [], { key: file });
    }),
    verify(folder, [], { key: KEY }),
    verify(folder, [], { key: "/TEST-missing" }),
    verify("/TEST-missing"),
    verify(folder, ["--way-back"]),
    verify(folder, ["--running"]),
    verify(folder, ["--running", "/TEST-missing"]),
    verify(folder, ["--CANARY"]),
    ...["jq", "ssh-keygen"].map((missing) => verify(folder, [], { missing })),
  ];
  for (const { code, lines, error } of answers) {
    assert.equal(code, 2, error);
    assert.deepEqual(lines, []);
    assert.match(error, /^release-verify: /);
  }
});
