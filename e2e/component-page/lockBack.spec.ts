import { expect, test } from "../fixtures/listeners.ts";
import { PAGE } from "./page.ts";

// T-UIX-03 with the real button "Back" of the browser. Playwright switches the back/forward cache of
// Chromium off, so this file starts a browser with it.
test.use({
  launchOptions: { ignoreDefaultArgs: ["--disable-back-forward-cache"] },
});

test(
  "T-UIX-03 Back to a kept page of an open vault shows nothing of it after a lock",
  { tag: ["@no-repeat", "@NFR-67"] },
  async ({ page, context }) => {
    let appState = "OPEN";
    await context.route("**/api/me", (route) =>
      route.fulfill({ json: { appState, roles: [], version: "TEST-0.0.1" } }),
    );
    await context.route("**/api/documents/*", (route) =>
      route.fulfill({ json: { title: "CANARY-record" } }),
    );
    // Only this test needs it: which pages came back from the cache, and what they still held.
    await context.addInitScript(() => {
      window.addEventListener("pageshow", (event) => {
        if (!event.persisted) return;
        const held = document.body.textContent.includes("CANARY-");
        sessionStorage.setItem("TEST-back", held ? "full" : "empty");
      });
    });
    await page.goto(`${PAGE}#lock`);
    const record = page.getByRole("paragraph").filter({ hasText: "CANARY-" });
    await expect(record).toBeVisible();
    await page.goto("/?TEST");
    appState = "LOCKED";
    await page.goBack();
    await expect(page.getByRole("heading", { level: 1 })).toHaveText(
      "TEST locked",
    );
    await expect(record).toHaveCount(0);
    const { back, reasons } = await page.evaluate(() => {
      const [entry] = performance.getEntriesByType("navigation");
      return {
        back: sessionStorage.getItem("TEST-back"),
        reasons: JSON.stringify(entry),
      };
    });
    // "empty" also proves that the browser had kept the page.
    expect(back, reasons).toBe("empty");
  },
);
