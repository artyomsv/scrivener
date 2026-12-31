import { existsSync, readFileSync } from "node:fs";
import { expect, test } from "../../fixtures/listeners.ts";

test("TEST-trial red once on each machine", async ({ page }, testInfo) => {
  await page.goto("/");
  await expect(page.locator("#root")).toBeAttached();
  if (testInfo.repeatEachIndex === 1) {
    const file = `${process.env["E2E_SECRETS_FOLDER"] ?? ""}/TEST-canary`;
    const text = existsSync(file) ? readFileSync(file, "utf8").trim() : "TEST";
    await page.evaluate((title) => {
      document.title = title;
    }, text);
    await expect(page).toHaveTitle("TEST never", { timeout: 100 });
  }
});
