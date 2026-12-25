// Signed releases in temporary folders, and ci/release-verify.sh on a computer that has only the
// programs that the script names: no Git, no network program and no clone.

import assert from "node:assert/strict";
import { spawnSync } from "node:child_process";
import fs from "node:fs";
import path from "node:path";
import { REPOSITORY } from "../../changelog/test/kit.mjs";
import { makeFolder, releaseFiles } from "./kit.mjs";

const PROGRAMS = ["bash", "cp", "jq", "mktemp", "rm", "sed", "sha256sum"];
PROGRAMS.push("ssh-keygen");
export const NAMESPACE = "docvault-release";

/** A folder with links to these programs, and nothing else. */
function toolsWithout(missing) {
  const folder = makeFolder({});
  for (const name of PROGRAMS.filter((one) => one !== missing)) {
    const place = process.env.PATH.split(path.delimiter)
      .map((part) => path.join(part, name))
      .find((file) => fs.existsSync(file));
    assert.ok(place, `the program ${name} is missing`);
    fs.symlinkSync(place, path.join(folder, name));
  }
  return folder;
}
const ALL_TOOLS = toolsWithout(null);

/** The copy that a deployment has: this one file in a folder of its own. */
const COPY = path.join(
  makeFolder({
    "release-verify.sh": fs.readFileSync(
      path.join(REPOSITORY, "ci/release-verify.sh"),
    ),
  }),
  "release-verify.sh",
);

function keygen(...args) {
  const result = spawnSync("ssh-keygen", args, { encoding: "utf8" });
  assert.equal(result.status, 0, result.stderr);
}

/** A new key that only this run knows. Returns the file with the private key. */
export function makeKey() {
  const file = path.join(makeFolder({}), "TEST-key");
  keygen("-q", "-t", "ed25519", "-N", "", "-C", "TEST", "-f", file);
  return file;
}
export const KEY = makeKey();

export function sign(folder, key = KEY, namespace = NAMESPACE) {
  const file = path.join(folder, "release.json");
  fs.rmSync(`${file}.sig`, { force: true });
  keygen("-q", "-Y", "sign", "-f", key, "-n", namespace, file);
}

/** The folder of a signed release with this release.json, an object or a text. */
export function makeRelease(manifest, version = manifest.version) {
  const text = typeof manifest === "string" ? manifest : toText(manifest);
  const folder = makeFolder({ ...releaseFiles(version), "release.json": text });
  sign(folder);
  return folder;
}

const toText = (manifest) => `${JSON.stringify(manifest, null, 2)}\n`;

/** The file of a running version. */
export const makeRunning = (manifest) =>
  path.join(makeFolder({ "TEST.json": toText(manifest) }), "TEST.json");

/** The same release with another version. */
export function renamed(manifest, version) {
  const chart = `docvault-${version}.tgz`;
  const files = manifest.files.map((file) =>
    file.name === manifest.chart.file ? { ...file, name: chart } : file,
  );
  return {
    ...manifest,
    version,
    chart: { ...manifest.chart, file: chart, version },
    files,
  };
}

/** Runs the script. Returns the exit code, the lines of the answer and the error output. */
export function verify(folder, options = [], extra = {}) {
  const { key = `${KEY}.pub`, missing } = extra;
  const tools = missing ? toolsWithout(missing) : ALL_TOOLS;
  const bash = path.join(tools, "bash");
  const result = spawnSync(bash, [COPY, folder, key, ...options], {
    cwd: path.dirname(COPY),
    env: { PATH: tools },
    encoding: "utf8",
  });
  const { status: code, stdout, stderr } = result;
  assert.doesNotMatch(stdout + stderr, /CANARY/);
  return { code, lines: stdout.split("\n").slice(0, -1), error: stderr.trim() };
}

export function isRefused(result, code, title = code) {
  const { lines, error } = result;
  assert.deepEqual([lines, error], [[], `refused ${code}`], title);
  assert.equal(result.code, 1, title);
}

export function isGood(result, ...lines) {
  assert.deepEqual([result.lines, result.error], [lines, ""]);
  assert.equal(result.code, 0);
}
