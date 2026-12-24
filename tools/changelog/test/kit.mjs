// A copy of the tool in a temporary folder, with the same places as in the repository.

import { spawnSync } from "node:child_process";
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
  const parts = ["tools/changelog", "changelog.d/README.md"];
  parts.push("ci/secret-scan.sh", ".gitleaks.toml");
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

/** Runs Node in a kit. Returns the exit code and the whole output. */
export function runNode(root, args, extra = {}) {
  const env = { ...process.env, ...extra };
  // With this variable a test run inside a test run does nothing.
  delete env.NODE_TEST_CONTEXT;
  // Another folder than the root, because the tool finds the root itself.
  const cwd = path.join(root, "tools");
  const result = spawnSync(process.execPath, args, {
    cwd,
    env,
    encoding: "utf8",
  });
  return { code: result.status, out: result.stdout + result.stderr };
}

export function runTool(root, args = ["validate"], extra = {}) {
  return runNode(root, ["changelog/changelog.mjs", ...args], extra);
}
