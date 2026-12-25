import { expect, test } from "../../fixtures/listeners.ts";
import { compareWithReference } from "../../fixtures/reference.ts";

test(
  "T-REF-01 the start page beside the reference",
  { tag: ["@pr", "@NFR-65"] },
  async ({ page }) => {
    await page.goto("/");
    await expect(page.getByRole("heading", { level: 1 })).toBeVisible();
    // The pages differ, and the test is green: a person decides about a difference.
    expect(await compareWithReference(page, "p01", "ready")).toEqual([
      "reference-p01-ready-desktop-light.png",
      "reference-p01-ready-desktop-dark.png",
      "reference-p01-ready-phone-light.png",
    ]);
    // The page is still open after the pictures.
    await expect(page.getByRole("heading", { level: 1 })).toBeVisible();
  },
);

test(
  "a page in the wrong theme gives no picture",
  { tag: ["@pr", "@NFR-65"] },
  async ({ page }) => {
    await page.addInitScript(() => {
      localStorage.setItem("docvault.theme", "dark");
    });
    await page.goto("/");
    await expect(page.getByRole("heading", { level: 1 })).toBeVisible();
    await expect(compareWithReference(page, "p01", "ready")).rejects.toThrow(
      'The page shows the theme "dark" and not "light".',
    );
  },
);
