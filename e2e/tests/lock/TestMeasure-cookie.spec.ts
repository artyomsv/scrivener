import { expect, test } from "../../fixtures/vaultUser.ts";
import { makeVault } from "../documents/newVault.ts";

// Trial, never merge. How long after the first answer "locked" for the old cookie does the browser still send
// the old cookie? And how long does GET /api/me take?
test.use({ trace: "off", screenshot: "off" });
const ROUNDS = 40;

interface Call {
  start: number;
  end: number;
  state: string;
}

function rank(values: number[], part: number): string {
  const sorted = values.toSorted((a, b) => a - b);
  return (sorted[Math.min(sorted.length - 1, Math.floor(sorted.length * part))] ?? NaN).toFixed(0);
}

test("TEST-cookie", async ({ page, makeUser, vaultCode }) => {
  test.setTimeout(1_200_000);
  const user = await makeUser("is set up");
  await makeVault(page, user, vaultCode);
  const second = await page.context().newPage();
  // This tab must not lock the other one.
  await second.addInitScript(() => {
    BroadcastChannel.prototype.postMessage = () => undefined;
  });
  await second.goto("/privacy");
  await page.route(/\/api\/(?:me|changes)(?:\?|$)/, async (route) => {
    const response = await route.fetch();
    const answer = (await response.json()) as { appState?: string };
    const near = new Date(Date.now() + 110_000).toISOString();
    await route.fulfill({
      response,
      json: answer.appState === "OPEN" ? { ...answer, idleEndsAt: near, totalEndsAt: near } : answer,
    });
  });
  const gaps: number[] = [];
  const durations: number[] = [];
  const yes: number[] = [];
  let without = 0;
  for (let round = 0; round < ROUNDS; round += 1) {
    await page.goto("/documents");
    const dialog = page.getByRole("alertdialog");
    await dialog.getByRole("button", { name: "Unlock again now", exact: true }).click();
    await vaultCode.enter(dialog.getByLabel("Vault code", { exact: true }), "password app", 0);
    const start = () => second.evaluate(() => {
      const calls: unknown[] = [];
      const state = { calls, isOver: false };
      (window as unknown as { trial: unknown }).trial = state;
      let running = 0;
      let count = 0;
      const ask = async () => {
        if (running >= 20) return;
        running += 1;
        const start = performance.now();
        try {
          const answer = await fetch("/api/me", { cache: "no-store", headers: { "X-Requested-With": "JavaScript" } });
          const end = performance.now();
          const body = (await answer.json()) as { appState?: string };
          calls.push({ start, end, state: body.appState ?? String(answer.status) });
        } catch {
          calls.push({ start, end: performance.now(), state: "error" });
        }
        running -= 1;
      };
      const timer = setInterval(() => {
        if (state.isOver) clearInterval(timer);
        else if (count < 45) { count += 1; void ask(); }
      }, 5);
    });
    await page.unroute("**/unlock-key");
    await page.route("**/unlock-key", async (route) => {
      await start();
      await route.continue();
    });
    const answered = page.waitForResponse("**/unlock-key");
    await dialog.getByRole("button", { name: "Unlock", exact: true }).click();
    const response = await answered;
    expect(response.status()).toBe(200);
    yes.push(response.request().timing().responseStart);
    await page.waitForTimeout(1500);
    const calls = await second.evaluate(async () => {
      const state = (window as unknown as { trial: { calls: Call[]; isOver: boolean } }).trial;
      state.isOver = true;
      await new Promise((resolve) => setTimeout(resolve, 500));
      return state.calls;
    });
    const locked = calls.filter((call) => call.state === "LOCKED");
    durations.push(...calls.map((call) => call.end - call.start));
    const others = calls.filter((call) => call.state !== "LOCKED" && call.state !== "OPEN");
    if (others.length > 0) console.log(`OTHER ${JSON.stringify(others.slice(0, 3))} ${String(others.length)}`);
    if (locked.length === 0) {
      without += 1;
      continue;
    }
    const heard = Math.min(...locked.map((call) => call.end));
    const last = Math.max(...locked.map((call) => call.start));
    gaps.push(Math.max(0, last - heard));
  }
  console.log(
    `RESULT cookie: ${String(gaps.length)} of ${String(ROUNDS)} unlocks with an answer "locked", without ${String(without)}; ` +
      `old cookie still sent so many ms after the first "locked": ${gaps.map((gap) => gap.toFixed(0)).join(" ")}; ` +
      `GET /api/me ms (${String(durations.length)}): median ${rank(durations, 0.5)}, 99 % ${rank(durations, 0.99)}, max ${rank(durations, 1)}; ` +
      `unlock call ms: median ${rank(yes, 0.5)}, max ${rank(yes, 1)}`,
  );
  await page.goto("/privacy");
  await page.unrouteAll({ behavior: "ignoreErrors" });
});
