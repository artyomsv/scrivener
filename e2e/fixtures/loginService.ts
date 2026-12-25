import { execFile } from "node:child_process";
import { promisify } from "node:util";
import type { Page } from "@playwright/test";

// Takes Keycloak away from the real local stack. Only for a test with the tag @serial.

/** The name comes from deploy/local/compose.e2e.yml. */
const CONTAINER = "docvault-e2e-keycloak-1";
const ASK = "docvaultAskMe";

const run = promisify(execFile);

/** Keycloak takes connections and says nothing, and it keeps its state. */
export async function pauseLoginService(): Promise<void> {
  await run("docker", ["pause", CONTAINER]);
}

export async function resumeLoginService(): Promise<void> {
  await run("docker", ["unpause", CONTAINER]);
}

/**
 * The app gets the real answers of GET /api/me, but the test asks for them, with the cookies of the
 * page. Chromium writes each answer 503 of a server to the console, and the listeners refuse each line.
 */
export async function askForThePage(page: Page): Promise<void> {
  await page.exposeFunction(ASK, async () => {
    const answer = await page.request.get("/api/me");
    return [answer.status(), await answer.text()];
  });
  await page.addInitScript((name) => {
    const real = window.fetch.bind(window);
    window.fetch = async (input, init) => {
      const ask = (
        window as unknown as Record<string, () => Promise<[number, string]>>
      )[name];
      if (input !== "/api/me" || ask === undefined) return real(input, init);
      const [status, body] = await ask();
      const type =
        status === 200 ? "application/json" : "application/problem+json";
      return new Response(body, { status, headers: { "Content-Type": type } });
    };
  }, ASK);
}
