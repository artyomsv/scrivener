import { accessibilityFaults } from "../fixtures/accessibility.ts";
import { expect, test } from "../fixtures/listeners.ts";
import { PAGE, shownChoice } from "./page.ts";

for (const language of ["en", "de"]) {
  test.describe(() => {
    test.use({ locale: language === "en" ? "en-GB" : "de-CH" });

    test(
      `T-A11-01, T-A11-03 and T-A11-05 on the component page: ${language}`,
      { tag: "@NFR-65" },
      async ({ page }) => {
        // Many controls, and the keyboard goes over all of them two times.
        test.setTimeout(90_000);
        await page.emulateMedia({ reducedMotion: "reduce" });
        // Without a choice, the page follows the system.
        await page.goto(PAGE);
        await expect(shownChoice(page)).toHaveText(
          `Theme: system. Language: ${language}.`,
        );
        // The loading shapes come after 200 ms.
        await expect(
          page.getByRole("heading", { name: "Reading TEST-Scan.jpg" }),
        ).toBeVisible();
        expect(await accessibilityFaults(page)).toEqual([]);
      },
    );
  });
}
