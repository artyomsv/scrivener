import path from "node:path";
import {
  COLUMN_WIDTHS,
  TEXT_SIZES,
  wordsOutside,
} from "../../fixtures/columnWords.ts";
import { expect, test } from "../../fixtures/listeners.ts";
import { takePicture } from "../../fixtures/picture.ts";
import { turnOnSetup, VaultPaths } from "./setup.ts";

const PICTURES = path.join(import.meta.dirname, "../../test-results/pictures");

const TITLES = {
  en: "Continue with your set-up",
  de: "Richten Sie Ihren Tresor weiter ein",
};

for (const language of ["en", "de"] as const) {
  test.describe(() => {
    test.use({ locale: language === "en" ? "en-GB" : "de-CH" });

    test(
      `the left column of the set-up holds its words: ${language}`,
      { tag: ["@pr", "@NFR-65"] },
      async ({ page }) => {
        // Step 4 has the longest name, and a phone shows only the name of the open step.
        const paths = new VaultPaths();
        paths.save("ACTIVE");
        await paths.start(page);
        await turnOnSetup(page);
        await page.goto("/setup");
        await expect(
          page.getByRole("heading", { level: 2, name: TITLES[language] }),
        ).toBeVisible();
        // The column begins with the title of the page.
        const title = page.getByRole("heading", { level: 1 });
        const found: Record<string, string[]> = {};
        for (const width of COLUMN_WIDTHS) {
          await page.setViewportSize({ width, height: 800 });
          for (const size of TEXT_SIZES) {
            const words = await wordsOutside(title, size);
            if (words.length > 0) {
              found[`${String(width)} px, ${String(size)} %`] = words;
            }
            await takePicture(page, {
              path: path.join(
                PICTURES,
                `p02-words-${String(width)}-${String(size)}-${language}.png`,
              ),
              scale: "css",
            });
          }
        }
        expect(found).toEqual({});
      },
    );
  });
}
