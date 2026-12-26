import { execFile } from "node:child_process";
import { promisify } from "node:util";
import type { Page } from "@playwright/test";
import { expect, expectRefusal } from "./listeners.ts";

// Takes vault-service away from the real local stack. Only for a test with the tag @serial.

/** The name comes from deploy/local/compose.e2e.yml. */
const CONTAINER = "docvault-e2e-vault-service-1";
/** "web" finds the new container after max 10 seconds, and before that the service must start. */
const START = { timeout: 90_000 };

const run = promisify(execFile);

/** "stop": nobody takes a connection. "pause": the service takes it and says nothing. */
export type Away = "stop" | "pause";

export async function takeServiceAway(way: Away): Promise<void> {
  await run("docker", [way, CONTAINER]);
}

export async function bringServiceBack(page: Page, way: Away): Promise<void> {
  await run("docker", [way === "stop" ? "start" : "unpause", CONTAINER]);
  await expect
    .poll(async () => {
      const answer = await page.request.get("/api/public-config");
      return answer.status();
    }, START)
    .toBe(200);
}

/** Chromium writes a line for each answer of "web" without the service. The page asks again by itself. */
export function expectNoService(page: Page): void {
  for (let line = 0; line < 20; line += 1) {
    for (const status of [502, 504]) {
      expectRefusal(page, { path: /^\/api\//, status });
    }
  }
}
