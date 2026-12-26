import type { Page } from "@playwright/test";
import { expect, test } from "../../fixtures/listeners.ts";
import { compareWithReference } from "../../fixtures/reference.ts";

// The header above the pages for everybody and the set-up (part 08, section 15). The welcome page has
// only the logo there.

/** The parts of the header, from left to right. */
async function partsOf(page: Page) {
  const header = page.getByRole("banner");
  const parts = [
    ...(await header.getByRole("link").all()),
    ...(await header.getByRole("button").all()),
  ];
  const boxes = await Promise.all(parts.map((part) => part.boundingBox()));
  return boxes.map((box) => {
    if (box === null) throw new Error("A part of the header is hidden.");
    return box;
  });
}

for (const locale of ["en-GB", "de-CH"]) {
  test.describe(() => {
    test.use({ locale });

    test(
      `the header has one line on a phone: ${locale}`,
      { tag: ["@pr", "@NFR-65"] },
      async ({ page }) => {
        await page.setViewportSize({ width: 390, height: 844 });
        await page.goto("/privacy");
        await expect(page.getByRole("heading", { level: 1 })).toBeVisible();
        const parts = await partsOf(page);
        expect(parts).toHaveLength(4);
        const middles = parts.map(({ y, height }) => y + height / 2);
        expect(Math.max(...middles) - Math.min(...middles)).toBeLessThan(4);
        for (const { width, height } of parts) {
          expect(Math.min(width, height)).toBeGreaterThanOrEqual(44);
        }

        // It wraps in a narrow window, and nobody must scroll to the side.
        await page.setViewportSize({ width: 320, height: 568 });
        const room = await page.evaluate(
          () => window.innerWidth - document.documentElement.scrollWidth,
        );
        expect(room).toBeGreaterThanOrEqual(0);
      },
    );
  });
}

test(
  "T-REF-01 the header beside the reference",
  { tag: ["@pr", "@NFR-65"] },
  async ({ page }) => {
    await page.goto("/privacy");
    await expect(page.getByRole("heading", { level: 1 })).toBeVisible();
    expect(
      await compareWithReference(page, "p31", "ready", "header"),
    ).toContain("reference-p31-header-phone-light.png");
  },
);
