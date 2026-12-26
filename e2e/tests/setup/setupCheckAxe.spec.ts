import { pageFaults } from "../../fixtures/accessibility.ts";
import { expect, test } from "../../fixtures/listeners.ts";
import { turnOnSetup, VaultPaths } from "./setup.ts";

// See startPageAxe.spec.ts.
test.use({ trace: "off" });

const OTHER_CODE = "000G-40R4-0M30-E209-185G-R38E-1W81-24GK-FVAM";
const WORDS = {
  en: {
    title: "Enter the code that you saved",
    field: "Vault code",
    failed: "The code did not open the vault.",
  },
  de: {
    title: "Geben Sie den gespeicherten Code ein",
    field: "Tresorcode",
    failed: "Der Code hat den Tresor nicht geöffnet.",
  },
};

for (const language of ["en", "de"] as const) {
  test.describe(() => {
    test.use({ locale: language === "en" ? "en-GB" : "de-CH" });
    const { title, field, failed } = WORDS[language];

    test(
      `T-A11-01, T-A11-03 and T-A11-05 on the test of the code: ${language}`,
      { tag: ["@pr", "@NFR-65"] },
      async ({ page }) => {
        await page.clock.install();
        const paths = new VaultPaths();
        paths.save();
        await paths.start(page);
        await turnOnSetup(page);
        await page.goto("/setup");
        await expect(
          page.getByRole("heading", { level: 2, name: title }),
        ).toBeVisible();
        expect(await pageFaults(page, "P02")).toEqual([]);

        await page.getByLabel(field, { exact: true }).fill(OTHER_CODE);
        await page.getByLabel(field, { exact: true }).press("Enter");
        await expect(page.getByRole("main")).toContainText(failed);
        // The component library speaks a busy button in an element of its own for 7 seconds.
        await page.clock.runFor("10");
        expect(await pageFaults(page, "P02")).toEqual([]);
      },
    );
  });
}
