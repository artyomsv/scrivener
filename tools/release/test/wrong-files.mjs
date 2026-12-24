// Files that are nearly a release.json. The schema and ci/release-verify.sh both have the rules of
// the form, so both tests read this list and no rule can be in only one of them.

import { CHART, makeProduct, release, write } from "./kit.mjs";

/** A good file in which no list is empty, so each rule meets a value. */
function makeGood() {
  const { root } = makeProduct({
    [CHART]: '{ "required": ["test", "secrets"] }\n',
    "pack-test/src/main/java/TEST.java": 'new PackInfo("test", "1970.0")\n',
    "testdata/formats/test_a/v1.bin": "TEST",
  });
  release(root, "0.0.1");
  const proof = { candidateRun: 7, fullRun: 8 };
  return { ...write(root, "0.0.1"), proof };
}
export const GOOD = makeGood();
const isObject = (value) => value !== null && typeof value === "object";

/** Each place of the file that "choose" takes: its path as a list of keys. */
export function places(value, choose, place = []) {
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
  return { place: place.join("."), file: box.file };
}

export const OBJECTS = places(
  GOOD,
  (one) => isObject(one) && !Array.isArray(one),
);
export const TEXTS = places(GOOD, (value) => typeof value === "string");

/** One more field in each object. */
export const unknownFields = () =>
  OBJECTS.map((place) =>
    changed(place, (parent, key) => (parent[key].CANARY = 0)),
  );

/** Each field of each object away. */
export const missingFields = () =>
  OBJECTS.flatMap((place) => {
    const object = place.reduce((value, key) => value[key], GOOD);
    return Object.keys(object).map((name) =>
      changed([...place, name], (parent, key) => delete parent[key]),
    );
  });

/** A secret, an address and a line end in each text. */
export const wrongTexts = () =>
  TEXTS.flatMap((place) => {
    const old = place.reduce((value, key) => value[key], GOOD);
    const planted = ["CANARY+/secret==", "https://CANARY.invalid"];
    return [...planted, "CANARY:5432", `${old}\n`].map((text) =>
      changed(place, (parent, key) => (parent[key] = text)),
    );
  });

const VALUES = [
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
  ["formats.lockedRecords", { type: "test_a", writes: 1, reads: 1 }],
  ["formats.lockedRecords.0.type", "Test"],
  ["formats.lockedRecords.0.reads", -1],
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

/** A tag, a short ID and other wrong values. */
export const wrongValues = () => [
  ...VALUES.map(([place, value]) =>
    changed(place.split("."), (parent, key) => (parent[key] = value)),
  ),
  ...[null, [], 0, "CANARY"].map((file) => ({ place: "", file })),
];
