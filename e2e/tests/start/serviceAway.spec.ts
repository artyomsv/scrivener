import type { Locator, Page } from "@playwright/test";
import { expect, test } from "../../fixtures/listeners.ts";
import {
  askAllWorkers,
  bringServiceBack,
  expectNoService,
  repairService,
  takeServiceAway,
} from "../../fixtures/vaultService.ts";

// Screen X2 with a service that is really away (part 09, section 9: at most 5 seconds). When the service
// is back, the page goes on by itself after its pause (part 08, section 14.7).

const LIMIT_MS = 5000;
const LONGEST_PAUSE_S = 60;

/** The time from the start of the page until the element is there. */
async function shownAfter(page: Page, element: Locator): Promise<number> {
  // Not "toBeVisible": it looks only once each second.
  await element.waitFor({ timeout: 30_000 });
  return Math.round(await page.evaluate(() => performance.now()));
}

/** Moves the clock of the page. In steps, because the page sets the timer for each second anew. */
async function secondsUntil(page: Page, element: Locator): Promise<number> {
  let seconds = 0;
  await expect
    .poll(
      async () => {
        if (await element.isVisible()) return true;
        await page.clock.runFor(1000);
        seconds += 1;
        return false;
      },
      { timeout: 15_000, intervals: [50] },
    )
    .toBe(true);
  return seconds;
}

// Also after a red test and after one that ran out of time.
test.afterEach(async () => {
  await repairService();
});

for (const way of ["stop", "pause"] as const) {
  test(
    `the page says soon that the service is away: ${way}`,
    { tag: ["@serial", "@NFR-65"] },
    async ({ page }) => {
      test.setTimeout(150_000);
      expectNoService(page);
      const loading = page.getByRole("heading", {
        name: "The page is loading.",
      });
      const away = page.getByRole("heading", {
        name: "The service is not ready.",
      });
      const before = Date.now();
      await takeServiceAway(way);
      await page.goto("/");
      // A stopped service can give its fault before the page has waited for 1 second.
      if (way === "pause") {
        const loadingAfter = await shownAfter(page, loading);
        console.log(`"The page is loading." after ${String(loadingAfter)} ms`);
        expect(loadingAfter).toBeLessThan(2000);
      }
      const awayAfter = await shownAfter(page, away);
      console.log(
        `${way}: "The service is not ready." after ${String(awayAfter)} ms`,
      );
      expect(awayAfter).toBeLessThanOrEqual(LIMIT_MS);
      await page.clock.install();
      // Without the service, a worker of "web" can learn a wrong address, and it must forget it soon.
      if (way === "stop") expect(await askAllWorkers()).not.toContain(200);
      await bringServiceBack(page, way);
      console.log(`${way}: ${String(Date.now() - before)} ms for all`);

      // Nobody loads the page again. Only the clock of the page goes faster.
      const seconds = await secondsUntil(
        page,
        page.getByRole("link", { name: "Log in" }),
      );
      console.log(
        `${way}: goes on after max ${String(seconds)} s of its pause`,
      );
      expect(seconds).toBeLessThanOrEqual(LONGEST_PAUSE_S);
    },
  );
}
