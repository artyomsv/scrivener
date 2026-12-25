import { axeFaults } from "../../fixtures/axe.ts";
import { expect, test } from "../../fixtures/listeners.ts";

// A trace would hold the program of axe with its foreign addresses, and then ci/report-guard.sh
// stops the upload of all reports. The message of a red test names the rule and the element.
test.use({ trace: "off" });

for (const theme of ["light", "dark"] as const) {
  for (const locale of ["en-GB", "de-CH"]) {
    test.describe(() => {
      test.use({ locale, colorScheme: theme });

      test(
        `axe finds nothing on the start page: ${theme} ${locale}`,
        { tag: ["@pr", "@NFR-65"] },
        async ({ page }) => {
          await page.goto("/");
          const heading = page.getByRole("heading", { level: 1 });
          await expect(heading).toBeVisible();
          // axe does not judge the contrast of letters that are higher than their line, and this
          // page has no other text.
          await heading.evaluate((element) => {
            element.style.lineHeight = "normal";
          });
          expect(await axeFaults(page)).toEqual([]);
        },
      );
    });
  }
}
