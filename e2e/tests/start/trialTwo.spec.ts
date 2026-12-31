import { expect, test } from "../../fixtures/listeners.ts";

test("TEST-trial two", async ({ page }) => {
  await page.goto("/");
  await expect(page.locator("#root")).toBeAttached();
});
