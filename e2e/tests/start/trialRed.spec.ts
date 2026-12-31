import { writeFileSync } from "node:fs";
import { expect, test } from "../../fixtures/listeners.ts";
import { target } from "../../target.ts";

test("TEST red once with a secret in its page", { tag: "@pr" }, async ({ page }, testInfo) => {
  const marker = ["CANARY", "TEST", "secret", "of", "the", "stack"].join("-");
  writeFileSync(`${target.secretsFolder}/TEST-canary`, `${marker}\n`);
  await page.goto("/welcome");
  await expect(page.getByRole("heading", { level: 1 })).toBeVisible();
  await page.evaluate((text) => {
    document.title = text;
  }, marker);
  await page.evaluate(() => document.title);
  expect(testInfo.repeatEachIndex).not.toBe(6);
});
