// Looks for private data in fragments with the rules of ci/secret-scan.sh and .gitleaks.toml
// (part 09, section 6). There is no second list of rules here.
//
// The scan reads what is staged in the repository of the current folder. So the fragments go into
// an empty repository in a temporary folder, with one planted value. If the scan does not find
// that value, it did not work, and nothing is called clean.

import { spawnSync } from "node:child_process";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { CannotCheck, FOLDER } from "./fragments.mjs";

const PLANTED = "planted.md";
// Joined at run time, or the scan of this repository would find this line.
const PLANTED_VALUE = ["756", "0000", "0000", "00"].join(".");
const FOUND = /^FOUND (\S+) "([^"]*)" line ([0-9]+)/;

function run(folder, command, args) {
  // A Git hook sets GIT_DIR and GIT_INDEX_FILE, which point to the real repository.
  const env = Object.fromEntries(
    Object.entries(process.env).filter(([name]) => !name.startsWith("GIT_")),
  );
  env.GIT_CONFIG_NOSYSTEM = "1";
  env.GIT_CONFIG_GLOBAL = "/dev/null";
  const result = spawnSync(command, args, {
    cwd: folder,
    env,
    encoding: "utf8",
    timeout: 120_000,
  });
  if (result.error) {
    throw new CannotCheck(`${command} did not run: ${result.error.message}`);
  }
  return result;
}

function git(folder, ...args) {
  const result = run(folder, "git", args);
  if (result.status !== 0) {
    throw new CannotCheck(`git ${args[0]} failed: ${result.stderr.trim()}`);
  }
}

function scan(folder, script) {
  const result = run(folder, "bash", [script, "--staged"]);
  // The planted value is always there, so 0 is a fault too.
  if (result.status !== 1) {
    throw new CannotCheck(
      `ci/secret-scan.sh ended with ${result.status} and not with 1: ${result.stderr.trim()}`,
    );
  }
  const findings = [];
  for (const line of result.stdout.split("\n")) {
    const match = FOUND.exec(line);
    if (match) {
      const file = path.posix.basename(match[2]);
      findings.push({ file, rule: match[1], line: Number(match[3]) });
    }
  }
  if (!findings.some((finding) => finding.file === PLANTED)) {
    throw new CannotCheck("ci/secret-scan.sh did not find the planted value");
  }
  return findings.filter((finding) => finding.file !== PLANTED);
}

/**
 * The places of private data in the fragments, never the values.
 *
 * @param {{file: string, bytes: Buffer}[]} fragments
 * @param {string} script the path of ci/secret-scan.sh
 * @returns {{file: string, rule: string, line: number}[]}
 */
export function findPrivateData(fragments, script) {
  if (fragments.length === 0) return [];
  if (!fs.existsSync(script)) {
    throw new CannotCheck("ci/secret-scan.sh is missing");
  }
  const work = fs.mkdtempSync(path.join(os.tmpdir(), "changelog-"));
  try {
    fs.mkdirSync(path.join(work, FOLDER));
    for (const { file, bytes } of fragments) {
      fs.writeFileSync(path.join(work, FOLDER, file), bytes);
    }
    fs.writeFileSync(path.join(work, FOLDER, PLANTED), `${PLANTED_VALUE}\n`);
    git(work, "init", "--quiet");
    git(work, "add", "--force", "--", FOLDER);
    return scan(work, script);
  } finally {
    fs.rmSync(work, { recursive: true, force: true });
  }
}
