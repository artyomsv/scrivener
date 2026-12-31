import { test } from "../../fixtures/listeners.ts";
import { expect } from "../../fixtures/listeners.ts";
import { OpenVault, openDocument } from "./lock.ts";

// Trial: a lock at a fixed time after the load event of the window.
for (const after of [500, 1500, 2500, 2700, 2800, 2850, 2900, 2950, 3000, 3100, 3500, 5000]) {
  test(`a lock ${String(after)} ms after the load`, { tag: ["@pr", "@no-repeat"] }, async ({ page }) => {
    const vault = new OpenVault();
    await vault.start(page);
    await openDocument(page);
    await page.evaluate(
      (wait) =>
        new Promise<void>((resolve) => {
          const [entry] = performance.getEntriesByType("navigation") as PerformanceNavigationTiming[];
          const left = (entry?.loadEventEnd ?? 0) + wait - performance.now();
          setTimeout(() => {
            const button = [...document.querySelectorAll("button")].find((e) => (e.textContent ?? "").includes("Lock now"));
            button?.click();
            resolve();
          }, Math.max(0, left));
        }),
      after,
    );
    await expect(page).toHaveURL(/\/unlock$/);
    await page.waitForTimeout(4_000);
  });
}
