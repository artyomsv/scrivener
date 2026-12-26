import type { Locator, Page } from "@playwright/test";
import { expect, test } from "../../fixtures/listeners.ts";
import {
  bringServiceBack,
  expectNoService,
  takeServiceAway,
} from "../../fixtures/vaultService.ts";

// Screen X2 with a service that is really away (part 09, section 9: at most 5 seconds).

const LIMIT_MS = 5000;

/** The time from the start of the page until the element is there. */
async function shownAfter(page: Page, element: Locator): Promise<number> {
  // Not "toBeVisible": it looks only once each second.
  await element.waitFor({ timeout: 30_000 });
  return Math.round(await page.evaluate(() => performance.now()));
}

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
      try {
        await page.goto("/");
        // A stopped service can give its fault before the page has waited for 1 second.
        if (way === "pause") {
          const loadingAfter = await shownAfter(page, loading);
          console.log(
            `"The page is loading." after ${String(loadingAfter)} ms`,
          );
          expect(loadingAfter).toBeLessThan(2000);
        }
        const awayAfter = await shownAfter(page, away);
        console.log(
          `${way}: "The service is not ready." after ${String(awayAfter)} ms`,
        );
        expect(awayAfter).toBeLessThanOrEqual(LIMIT_MS);
      } finally {
        await bringServiceBack(page, way);
      }
      console.log(`${way}: ${String(Date.now() - before)} ms for all`);

      // The page also asks again by itself, but its pause can be long.
      await page.goto("/");
      await expect(page.getByRole("link", { name: "Log in" })).toBeVisible();
    },
  );
}
