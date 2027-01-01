// A small product in a SHA-256 repository, with the changelog tool and the writer of release.json.

import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import {
  commit,
  makeRepository,
  REPOSITORY,
  runGit,
  runNode,
  runTool,
} from "../../changelog/test/kit.mjs";

export const MIGRATIONS = "vault-service/src/main/resources/db/migration";
export const CONTRACT = "job-contract/src/main/resources/contract";
export const CHART = "deploy/helm/docvault/values.schema.json";
/** A Flyway file that says: only an app of this schema or a newer one works. */
export const ageOf = (number) =>
  `CREATE OR REPLACE FUNCTION ops.oldest_app_schema() RETURNS integer LANGUAGE sql STABLE RETURN ${number};\n`;
export const digest = (sign) => `sha256:${sign.repeat(64)}`;

/** The sources of release.json in their smallest form. */
const SOURCES = {
  [`${MIGRATIONS}/V1__test_a.sql`]: ageOf(1),
  [`${CONTRACT}/v1/TEST.schema.json`]: "{}\n",
  "testdata/formats/README.md": "# TEST\n",
  "deploy/images/docker-bake.hcl":
    'group "default" {\n  targets = ["test-a", "test-b"]\n}\n',
  "deploy/images.lock": `# TEST
test-db 0 docker.io/library/test-db@${digest("1")}
test-tool 0 docker.io/test/test-tool@${digest("2")}
`,
  "deploy/local/compose.yml": `services:
  test-db:
    image: docker.io/library/test-db@${digest("1")}
`,
};
/** The same sources in this repository. Not "deploy", because it can hold private files. */
const REAL = [
  MIGRATIONS,
  CONTRACT,
  "testdata/formats/README.md",
  "deploy/images/docker-bake.hcl",
  "deploy/images.lock",
  "deploy/local/compose.yml",
  "deploy/ops/backup.sh",
  "deploy/ops/backup-keep.sh",
  "deploy/ops/backup-stop.sh",
];
const PROGRAM = ["tools/release", "deploy/release"];

const folders = [];
process.on("exit", () => {
  for (const folder of folders) {
    fs.rmSync(folder, { recursive: true, force: true });
  }
});

function copy(root, places) {
  for (const place of places) {
    fs.cpSync(path.join(REPOSITORY, place), path.join(root, place), {
      recursive: true,
    });
  }
}

/** A product with these files, null leaves one out. "start" is a commit before the first release. */
export function makeProduct(files = {}) {
  const { root } = makeRepository();
  copy(root, PROGRAM);
  const all = Object.entries({ ...SOURCES, ...files });
  const wanted = all.filter(([, text]) => text !== null);
  return { root, start: commit(root, Object.fromEntries(wanted)) };
}

/** A product with the sources of this repository. */
export function makeRealProduct() {
  const { root } = makeRepository();
  copy(root, [...PROGRAM, ...REAL]);
  return { root, start: commit(root, {}) };
}

/** Makes a release of the changelog tool with its commit and its tag, after these changes. */
export function release(root, version, files = {}, ...options) {
  commit(root, files);
  const { code, out } = runTool(root, ["release", version, ...options]);
  assert.equal(code, 0, out);
  const id = commit(root, {});
  runGit(root, "tag", `v${version}`);
  return id;
}

/** A folder outside of the repository with these files. */
export function makeFolder(files) {
  const folder = fs.mkdtempSync(path.join(os.tmpdir(), "release-test-"));
  folders.push(folder);
  for (const [name, text] of Object.entries(files)) {
    fs.writeFileSync(path.join(folder, name), text);
  }
  return folder;
}

/** The checks of a good candidate (part 11, section 4.4). */
export const PASSED = {
  scan: "passed",
  imageRules: "passed",
  stack: "passed",
  browser: "passed",
};

export function makeCandidate(commitId, changes = {}) {
  const image = (name, sign) => ({
    name,
    digest: digest(sign),
    builtFrom: commitId,
  });
  return {
    candidateVersion: 1,
    commit: commitId,
    run: 7,
    attempt: 1,
    images: [image("test-b", "b"), image("test-a", "a")],
    bases: [],
    checks: PASSED,
    ...changes,
  };
}

/** The files of a release of this version. */
export const releaseFiles = (version) => ({
  [`docvault-${version}.tgz`]: "TEST-chart",
  "smoke.sh": "TEST-smoke",
  "test-a.cdx.json": "TEST-a",
  "test-b.cdx.json": "TEST-b",
});

/** The options of a real release with this candidate and these files. */
export function realOptions(version, candidate, files = releaseFiles(version)) {
  const folder = makeFolder({ "candidate.json": JSON.stringify(candidate) });
  const file = path.join(folder, "candidate.json");
  const place = makeFolder(files);
  return ["--candidate", file, "--full-run", "8", "--files", place];
}

export function runWriter(root, ...args) {
  return runNode(root, ["release/release-json.mjs", ...args]);
}

/** Writes a release.json and returns its object. Without options it is a dry run. */
export function write(root, version, ...options) {
  const more = options.length > 0 ? options : ["--dry-run"];
  const { code, out } = runWriter(root, "write", version, ...more);
  assert.equal(code, 0, out);
  return JSON.parse(out);
}

export function isRefused({ code, out }, reason) {
  assert.equal(code, 1, out);
  assert.match(out, reason);
  // The log is public.
  assert.doesNotMatch(out, /CANARY/);
}
