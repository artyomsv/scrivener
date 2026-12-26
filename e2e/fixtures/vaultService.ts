import { execFile } from "node:child_process";
import { promisify } from "node:util";
import { type Page, request } from "@playwright/test";
import { target } from "../target.ts";
import { expect, expectRefusal } from "./listeners.ts";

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

/** Each request has its own connection, so another worker of "web" can get it. */
async function askOnNewConnection(): Promise<number> {
  const connection = await request.newContext({ baseURL: target.baseUrl });
  try {
    const answer = await connection.get("/api/public-config");
    return answer.status();
  } finally {
    await connection.dispose();
  }
}

/** The different answers of the workers of "web". */
export async function askAllWorkers(): Promise<number[]> {
  const answers = await Promise.all(
    Array.from({ length: CONNECTIONS }, askOnNewConnection),
  );
  return [...new Set(answers)];
}

export async function bringServiceBack(page: Page, way: Away): Promise<void> {
  await run("docker", [way === "stop" ? "start" : "unpause", CONTAINER]);
  await expect
    .poll(async () => {
      const answer = await page.request.get("/api/public-config");
      return answer.status();
    }, START)
    .toBe(200);
  await expect.poll(askAllWorkers, ALL_WORKERS).toEqual([200]);
}

/** Chromium writes a line for each answer of "web" without the service. The page asks again by itself. */
export function expectNoService(page: Page): void {
  for (let line = 0; line < 20; line += 1) {
    for (const status of [502, 504]) {
      expectRefusal(page, { path: /^\/api\//, status });
    }
  }
}
