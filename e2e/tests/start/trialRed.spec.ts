import { expect, test } from "../../fixtures/listeners.ts";

test("TEST red once in 10 rounds", { tag: "@pr" }, async ({ page }, testInfo) => {
  await page.goto("/welcome");
  await expect(page.getByRole("heading", { level: 1 })).toBeVisible();
  expect(testInfo.repeatEachIndex).not.toBe(6);
});
