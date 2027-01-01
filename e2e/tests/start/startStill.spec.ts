import { expect, test } from "../../fixtures/listeners.ts";
import { SENTENCE } from "./welcome.ts";

test.use({ locale: "en-GB" });

// A press on a button that goes away before its end does nothing (part 08, section 6.2).
test(
  "the start shows no button until it knows its page",
  { tag: ["@pr", "@NFR-65"] },
  async ({ page }) => {
    const held = Promise.withResolvers<undefined>();
    await page.route("**/api/me", async (route) => {
      await held.promise;
      await route.continue();
    });
    await page.goto("/");
    const header = page.getByRole("banner");
    await expect(header).toBeVisible();
    await expect(header.getByRole("link")).toHaveCount(0);
    await expect(page.getByRole("button")).toHaveCount(0);

    held.resolve(undefined);
    await page.getByRole("button", { name: "Deutsch", exact: true }).click();
    await expect(page.getByRole("heading", { level: 1 })).toHaveText(
      SENTENCE.de,
    );
  },
);
