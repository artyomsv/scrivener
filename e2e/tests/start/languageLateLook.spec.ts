import { pageFaults } from "../../fixtures/accessibility.ts";
import { expect, test } from "../../fixtures/listeners.ts";
import { compareWithReference } from "../../fixtures/reference.ts";
import {
  breakFirstFile,
  buttonOf,
  expectTheProblem,
  type Language,
} from "./languageLate.ts";

// The look of the text for a language that does not come: in the footer of P01 and in the header of P31.

// See startPageAxe.spec.ts.
test.use({ trace: "off" });
test.use({ locale: "en-GB" });

const TAGS = { tag: ["@pr", "@NFR-65"] };
const PLACES = [
  { id: "P01", path: "/welcome", place: "contentinfo" },
  { id: "P31", path: "/privacy", place: "banner" },
] as const;
const LOCALES: { locale: string; other: Language }[] = [
  { locale: "en-GB", other: "de" },
  { locale: "de-CH", other: "en" },
];

for (const { id, path, place } of PLACES) {
  for (const { locale, other } of LOCALES) {
    test.describe(() => {
      test.use({ locale });

      test(
        `T-A11-01, T-A11-03 and T-A11-05 without the other language on ${id}: ${locale}`,
        TAGS,
        async ({ page }) => {
          await page.goto(path);
          // The page comes in its own file, and before that it has no title.
          await expect(page.getByRole("heading", { level: 1 })).toBeVisible();
          await breakFirstFile(page, other);
          await buttonOf(page, other).click();
          await expectTheProblem(page, place);
          expect(await pageFaults(page, id)).toEqual([]);
          await expectTheProblem(page, place);
        },
      );
    });
  }

  // The reference does not have this text. The normal state of the page is the nearest one.
  test(
    `T-REF-01 the text about the other language on ${id}`,
    TAGS,
    async ({ page }) => {
      await page.goto(path);
      // The page comes in its own file, and before that it has no title.
      await expect(page.getByRole("heading", { level: 1 })).toBeVisible();
      await breakFirstFile(page, "de");
      await buttonOf(page, "de").click();
      await expectTheProblem(page, place);
      const name = id.toLowerCase();
      expect(
        await compareWithReference(page, name, "ready", "language-late"),
      ).toEqual([
        `reference-${name}-language-late-desktop-light.png`,
        `reference-${name}-language-late-desktop-dark.png`,
        `reference-${name}-language-late-phone-light.png`,
      ]);
    },
  );
}

for (const width of [1280, 390]) {
  test(
    `the header buttons stay in their place at ${String(width)} px`,
    TAGS,
    async ({ page }) => {
      await page.setViewportSize({ width, height: 844 });
      await page.goto("/privacy");
      await expect(page.getByRole("heading", { level: 1 })).toBeVisible();
      await page.evaluate(() => document.fonts.ready.then(() => null));
      const button = page
        .getByRole("banner")
        .getByRole("group")
        .getByRole("button", { pressed: false });
      const before = await button.boundingBox();
      await breakFirstFile(page, "de");
      await button.click();
      await expectTheProblem(page, "banner");
      expect(await button.boundingBox()).toEqual(before);
    },
  );
}
