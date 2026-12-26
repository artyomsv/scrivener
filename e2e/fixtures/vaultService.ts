import { execFile } from "node:child_process";
import { get } from "node:https";
import { promisify } from "node:util";
import type { Page } from "@playwright/test";
import { target } from "../target.ts";
import { endRefusals, expect, expectRefusal } from "./listeners.ts";

// Takes vault-service away from the real local stack. Only for a test with the tag @serial.

/** The name comes from deploy/local/compose.e2e.yml. */
const CONTAINER = "docvault-e2e-vault-service-1";
const START = { timeout: 90_000 };
/** Part 09, section 9: "web" keeps an address for max 3 seconds. One more for the requests. */
const ALL_WORKERS = { timeout: 4000, intervals: [250] };
/** "web" has one worker for each processor, and nobody can choose one. */
const CONNECTIONS = 16;

const run = promisify(execFile);

/** "stop": nobody takes a connection. "pause": the service takes it and says nothing. */
export type Away = "stop" | "pause";

export async function takeServiceAway(way: Away): Promise<void> {
  await run("docker", [way, CONTAINER]);
}

/** Without an agent, each request has its own connection, so another worker of "web" can get it. */
function askOnNewConnection(): Promise<number | undefined> {
  return new Promise((resolve, reject) => {
    const address = new URL("/api/public-config", target.baseUrl);
    get(address, { agent: false }, (answer) => {
      answer.resume();
      resolve(answer.statusCode);
    }).on("error", reject);
  });
}

/** The different answers of the workers of "web". */
export async function askAllWorkers(): Promise<(number | undefined)[]> {
  const answers = await Promise.all(
    Array.from({ length: CONNECTIONS }, askOnNewConnection),
  );
  return [...new Set(answers)];
}

/** From now on, an answer 502 or 504 is a fault. */
export async function bringServiceBack(page: Page, way: Away): Promise<void> {
  await run("docker", [way === "stop" ? "start" : "unpause", CONTAINER]);
  await expect
    .poll(async () => {
      const answer = await page.request.get("/api/public-config");
      return answer.status();
    }, START)
    .toBe(200);
  await expect.poll(askAllWorkers, ALL_WORKERS).toEqual([200]);
  await endRefusals(page);
}

/** After a red test the service can still be away, and then each later test would be red too. */
export async function repairService(): Promise<void> {
  const { stdout } = await run("docker", [
    "inspect",
    "--format",
    "{{.State.Status}}",
    CONTAINER,
  ]);
  const state = stdout.trim();
  if (state === "paused") await run("docker", ["unpause", CONTAINER]);
  else if (state !== "running") await run("docker", ["start", CONTAINER]);
  await expect.poll(askAllWorkers, START).toEqual([200]);
}

/** Chromium writes a line for each answer of "web" without the service. The page asks again by itself. */
export function expectNoService(page: Page): void {
  for (let line = 0; line < 20; line += 1) {
    for (const status of [502, 504]) {
      expectRefusal(page, { path: /^\/api\//, status });
    }
  }
}
