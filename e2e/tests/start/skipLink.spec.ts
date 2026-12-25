import { expect, test } from "../../fixtures/listeners.ts";

const TAGS = { tag: ["@pr", "@NFR-65"] };

for (const path of ["/welcome", "/privacy"]) {
  test(`the first Tab on ${path} goes to the page`, TAGS, async ({ page }) => {
    await page.goto(path);
    await expect(page.getByRole("heading", { level: 1 })).toBeVisible();
    await page.keyboard.press("Tab");
    const skip = page.getByRole("link", { name: "Skip to content" });
    await expect(skip).toBeFocused();
    await expect(skip).toBeInViewport();
    await page.keyboard.press("Enter");
    await expect(page.getByRole("main")).toBeFocused();
    await expect(page).toHaveURL((url) => url.pathname === path && !url.hash);
  });
}
