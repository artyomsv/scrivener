import { spawnSync } from "node:child_process";
import { describe, expect, it } from "vitest";

interface Listing {
  config: {
    workers: number;
    forbidOnly: boolean;
    projects: { name: string; retries: number }[];
  };
}

/** Playwright reads its configuration in an own process. It starts no browser. */
function list(variables: Record<string, string>) {
  return spawnSync(
    process.execPath,
    [
      "node_modules/@playwright/test/cli.js",
      "test",
      "--list",
      "--pass-with-no-tests",
      "--reporter=json",
    ],
    {
      cwd: import.meta.dirname,
      encoding: "utf8",
      env: { ...process.env, ...variables },
    },
  );
}

describe("configuration of Playwright", { timeout: 60_000 }, () => {
  it("has the projects of part 11, two workers and no repeat", () => {
    const run = list({});
    expect(run.status, run.stderr).toBe(0);
    const { config } = JSON.parse(run.stdout) as Listing;
    expect(config.workers).toBe(2);
    expect(config.forbidOnly).toBe(true);
    expect(config.projects.map(({ name }) => name)).toEqual([
      "pr",
      "serial",
      "full-chromium",
      "full-firefox",
      "full-webkit",
      "stage",
    ]);
    expect(config.projects.every(({ retries }) => retries === 0)).toBe(true);
  });

  it("does not start with an unknown source of users", () => {
    const run = list({ E2E_USER_SOURCE: "TEST-unknown" });
    expect(run.status).toBe(1);
    expect(run.stdout + run.stderr).toContain("E2E_USER_SOURCE must be one of");
  });
});
