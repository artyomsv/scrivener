import { pageFaults } from "../../fixtures/accessibility.ts";
import { expect, test } from "../../fixtures/listeners.ts";

// See startPageAxe.spec.ts.
test.use({ trace: "off" });

const TAGS = { tag: ["@pr", "@NFR-65"] };
const HEADING = {
  en: "This page does not exist.",
  de: "Diese Seite gibt es nicht.",
};

for (const locale of ["en-GB", "de-CH"]) {
  test.describe(() => {
    test.use({ locale });

    test(
      `T-A11-01, T-A11-03 and T-A11-05 on page not found: ${locale}`,
      TAGS,
      async ({ page }) => {
        await page.goto("/TEST-unknown");
        const heading = page.getByRole("heading", { level: 1 });
        await expect(heading).toHaveText(
          locale === "de-CH" ? HEADING.de : HEADING.en,
        );
        expect(await pageFaults(page, "P32")).toEqual([]);
      },
    );
  });
}
