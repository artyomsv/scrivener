import { expect, test } from "../../fixtures/listeners.ts";

const TAGS = { tag: ["@pr", "@NFR-65", "@NFR-67"] };
const ID = "00000000-0000-4000-8000-000000000000";

test(
  "without a login, a page leads to the welcome page and is kept",
  TAGS,
  async ({ page }) => {
    await page.goto(`/documents/${ID}?text=CANARY-query#CANARY-part`);
    await expect(page).toHaveURL(/\/welcome$/);
    await expect(page).toHaveTitle(/^Welcome - /);
    const kept = await page.evaluate(() => ({
      session: Object.entries(sessionStorage),
      local: Object.entries(localStorage),
      ours: (history.state as { usr?: unknown } | null)?.usr ?? null,
    }));
    expect(kept).toEqual({
      session: [["docvault.return", `/documents/${ID}`]],
      local: [],
      ours: null,
    });
  },
);

test("the home page is not kept", TAGS, async ({ page }) => {
  await page.goto("/");
  await expect(page).toHaveURL(/\/welcome$/);
  expect(await page.evaluate(() => sessionStorage.length)).toBe(0);
});
