import { pageFaults } from "../../fixtures/accessibility.ts";
import { expect, test } from "../../fixtures/listeners.ts";
import {
  openVault,
  press,
  stepHeading,
  turnOnSetup,
  useTestCode,
  VaultPaths,
} from "./setup.ts";

// See startPageAxe.spec.ts.
test.use({ trace: "off" });

const WORDS = {
  en: {
    first: "Continue with your set-up",
    show: "Show my recovery key",
    shown: "Print this key now",
  },
  de: {
    first: "Richten Sie Ihren Tresor weiter ein",
    show: "Meinen Wiederherstellungsschlüssel anzeigen",
    shown: "Drucken Sie diesen Schlüssel jetzt",
  },
};

for (const language of ["en", "de"] as const) {
  test.describe(() => {
    test.use({ locale: language === "en" ? "en-GB" : "de-CH" });
    const { first, show, shown } = WORDS[language];

    test(
      `T-A11-01, T-A11-03 and T-A11-05 on the recovery key: ${language}`,
      { tag: ["@pr", "@NFR-65"] },
      async ({ page }) => {
        await page.clock.install();
        const paths = new VaultPaths();
        paths.save("ACTIVE");
        await paths.start(page);
        await turnOnSetup(page);
        await useTestCode(page);
        await page.goto("/setup");
        await expect(stepHeading(page, first)).toBeVisible();
        expect(await pageFaults(page, "P02")).toEqual([]);

        await openVault(page);
        await press(page, show);
        await expect(stepHeading(page, shown)).toBeVisible();
        // The component library speaks a busy button in an element of its own for 7 seconds.
        await page.clock.runFor("10");
        expect(await pageFaults(page, "P02")).toEqual([]);
      },
    );
  });
}
