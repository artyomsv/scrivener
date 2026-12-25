// A copy of the tool in a temporary folder, with the same places as in the repository.

import { execFile, spawnSync } from "node:child_process";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { fileURLToPath } from "node:url";

const TOOL = path.dirname(path.dirname(fileURLToPath(import.meta.url)));
export const REPOSITORY = path.resolve(TOOL, "../..");
const README = '# TEST\n\n"TEST-NAME" is a working name.\n';

const folders = [];
process.on("exit", () => {
  for (const folder of folders) {
    fs.rmSync(folder, { recursive: true, force: true });
  }
});

/** Makes a small repository with the tool, the rules for private data and these fragments. */
export function makeKit(fragments = {}) {
  const root = fs.mkdtempSync(path.join(os.tmpdir(), "changelog-test-"));
  folders.push(root);
  const parts = ["tools/changelog", "tools/migrations"];
  parts.push("changelog.d/README.md");
  parts.push("ci/secret-scan.sh", ".gitleaks.toml");
  parts.push("ci/file-guard.sh", "ci/hooks");
  for (const part of parts) {
    fs.cpSync(path.join(REPOSITORY, part), path.join(root, part), {
      recursive: true,
    });
  }
  fs.writeFileSync(path.join(root, "README.md"), README);
  for (const [file, text] of Object.entries(fragments)) {
    fs.writeFileSync(path.join(root, "changelog.d", file), text);
  }
  return root;
}

function nodeOptions(root, extra) {
  const env = { ...process.env, ...extra };
  // With this variable a test run inside a test run does nothing.
  delete env.NODE_TEST_CONTEXT;
  // Another folder than the root, because the tool finds the root itself.
  return { cwd: path.join(root, "tools"), env, encoding: "utf8" };
}

/** Runs Node in a kit. Returns the exit code and the whole output. */
export function runNode(root, args, extra = {}) {
  const result = spawnSync(process.execPath, args, nodeOptions(root, extra));
  return { code: result.status, out: result.stdout + result.stderr };
}

/** The same without waiting, so more than one can run at the same time. */
export function startNode(root, args, extra = {}) {
  const options = { ...nodeOptions(root, extra), maxBuffer: Infinity };
  return new Promise((resolve) => {
    execFile(process.execPath, args, options, (error, stdout, stderr) => {
      resolve({ code: error ? error.code : 0, out: stdout + stderr });
    });
  });
}

export function runTool(root, args = ["validate"], extra = {}) {
  return runNode(root, ["changelog/changelog.mjs", ...args], extra);
}

const TEST_GIT = {
  GIT_CONFIG_NOSYSTEM: "1",
  GIT_CONFIG_GLOBAL: "/dev/null",
  GIT_AUTHOR_NAME: "TEST",
  GIT_AUTHOR_EMAIL: "TEST@invalid",
  GIT_COMMITTER_NAME: "TEST",
  GIT_COMMITTER_EMAIL: "TEST@invalid",
};

/** Runs Git in a kit. Returns the exit code and the whole output. */
export function tryGit(root, ...args) {
  const result = spawnSync("git", args, {
    cwd: root,
    env: { ...process.env, ...TEST_GIT },
    encoding: "utf8",
  });
  const { status, stdout, stderr } = result;
  return { code: status, stdout, out: stdout + stderr };
}

export function runGit(root, ...args) {
  const { code, stdout, out } = tryGit(root, ...args);
  if (code !== 0) throw new Error(`git ${args[0]}: ${out}`);
  return stdout.trim();
}

/** Writes these files, or deletes one with null as its text. Returns the ID of the new commit. */
export function commit(root, files) {
  for (const [file, text] of Object.entries(files)) {
    const full = path.join(root, file);
    fs.mkdirSync(path.dirname(full), { recursive: true });
    if (text === null) fs.rmSync(full);
    else fs.writeFileSync(full, text);
  }
  runGit(root, "add", "--all", "--force");
  runGit(root, "commit", "--quiet", "--allow-empty", "--message=TEST");
  return runGit(root, "rev-parse", "HEAD");
}

/** A kit in a SHA-256 repository with one commit, which also holds these files. */
export function makeRepository(files = {}) {
  const root = makeKit();
  runGit(root, "init", "--quiet", "--object-format=sha256");
  return { root, start: commit(root, files) };
}
