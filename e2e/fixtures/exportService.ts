import { execFile } from "node:child_process";
import { mkdtempSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import path from "node:path";
import { promisify } from "node:util";
import { expect } from "./listeners.ts";
import { askAllWorkers } from "./vaultService.ts";
import { test as withVault } from "./vaultUser.ts";

// The real vault-service with the flag "export" on and with small parts (part 11, section 7.1). Both are settings
// of each operator, so the product has no switch for it. The stack has them only for the tests of this worker,
// so these tests need the tag @serial.

const CONTAINER = "docvault-e2e-vault-service-1";
const PROJECT = "com.docker.compose.project";
const OWN_FILE = "TEST-export.yml";
const START = { timeout: 90_000 };

/** Two made files of about 3 kB do not fit into one part. */
const OVERLAY = `services:
  vault-service:
    environment:
      DOCVAULT_FEATURES_EXPORT: "true"
      DOCVAULT_EXPORT_PART_BYTES: "5000"
`;

const run = promisify(execFile);

async function label(name: string): Promise<string> {
  const { stdout } = await run("docker", [
    "inspect",
    "--format",
    `{{index .Config.Labels "${PROJECT}.${name}"}}`,
    CONTAINER,
  ]);
  return stdout.trim();
}

/** Chromium stops a load when the address of a network card changes, and a new container has a new card. */
async function cardsAreReady(): Promise<void> {
  await expect
    .poll(async () => {
      const show = ["-6", "-oneline", "address", "show", "tentative"];
      return (await run("ip", show)).stdout;
    }, START)
    .toBe("");
}

/** Makes the container of vault-service again. All vaults are locked then. */
async function startService(more: readonly string[]): Promise<void> {
  const [files, folder] = await Promise.all([
    label("config_files"),
    label("working_dir"),
  ]);
  const own = files.split(",").filter((file) => !file.endsWith(OWN_FILE));
  await run("docker", [
    "compose",
    "--project-name",
    "docvault-e2e",
    "--project-directory",
    folder,
    ...[...own, ...more].flatMap((file) => ["--file", file]),
    "up",
    "--detach",
    "--wait",
    "--wait-timeout",
    "90",
    "--no-deps",
    "vault-service",
  ]);
  await cardsAreReady();
  await expect.poll(askAllWorkers, START).toEqual([200]);
}

export const test = withVault.extend<object, { exportIsOn: undefined }>({
  exportIsOn: [
    async ({}, use) => {
      const folder = mkdtempSync(path.join(tmpdir(), "TEST-export-"));
      const overlay = path.join(folder, OWN_FILE);
      writeFileSync(overlay, OVERLAY);
      try {
        await startService([overlay]);
        await use(undefined);
      } finally {
        // Also after a red test: each other test needs the service as it was.
        await startService([]);
        rmSync(folder, { recursive: true, force: true });
      }
    },
    { scope: "worker", auto: true, timeout: 240_000 },
  ],
});

export { expect };
