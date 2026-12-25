import { axeFaults } from "../../fixtures/axe.ts";
import { expect, test } from "../../fixtures/listeners.ts";

// See startPageAxe.spec.ts.
test.use({ trace: "off" });

const TAGS = { tag: ["@pr", "@NFR-65"] };
const HEADING = {
  en: "This page does not exist.",
  de: "Diese Seite gibt es nicht.",
};

for (const theme of ["light", "dark"] as const) {
  for (const locale of ["en-GB", "de-CH"]) {
    test.describe(() => {
      test.use({
        locale,
        colorScheme: theme,
        viewport: { width: 320, height: 568 },
      });

      test(
        `axe finds nothing on page not found at 320 px: ${theme} ${locale}`,
        TAGS,
        async ({ page }) => {
          await page.goto("/TEST-unknown");
          const heading = page.getByRole("heading", { level: 1 });
          await expect(heading).toHaveText(
            locale === "de-CH" ? HEADING.de : HEADING.en,
          );
          const tooWide = await page.evaluate(() => {
            const { scrollWidth, clientWidth } = document.documentElement;
            return scrollWidth - clientWidth;
          });
          expect(tooWide).toBe(0);
          expect(await axeFaults(page)).toEqual([]);
        },
      );
    });
  }
}
