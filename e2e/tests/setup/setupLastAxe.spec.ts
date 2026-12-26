import { pageFaults } from "../../fixtures/accessibility.ts";
import { expect, test } from "../../fixtures/listeners.ts";
import {
  openVault,
  press,
  stepHeading,
  TESTED_CODE,
  TESTED_KEY,
  turnOnSetup,
  useTestCode,
  VaultPaths,
} from "./setup.ts";

// See startPageAxe.spec.ts.
test.use({ trace: "off" });

const WORDS = {
  en: {
    show: "Show my recovery key",
    done: "I have the key on paper",
    type: "Type the key from the paper",
    first: "Group 1 of 9",
    check: "Check the key",
    wrong: "This is your vault code, not your recovery key.",
    warning: "If you lose all keys, the data is gone. We cannot help.",
  },
  de: {
    show: "Meinen Wiederherstellungsschlüssel anzeigen",
    done: "Ich habe den Schlüssel auf Papier",
    type: "Geben Sie den Schlüssel vom Papier ein",
    first: "Gruppe 1 von 9",
    check: "Schlüssel prüfen",
    wrong: "Das ist Ihr Tresorcode, nicht Ihr Wiederherstellungsschlüssel.",
    warning:
      "Wenn Sie alle Schlüssel verlieren, sind die Daten weg. Wir können nicht helfen.",
  },
};

for (const language of ["en", "de"] as const) {
  test.describe(() => {
    test.use({ locale: language === "en" ? "en-GB" : "de-CH" });
    const words = WORDS[language];

    test(
      `T-A11-01, T-A11-03 and T-A11-05 on the last steps: ${language}`,
      { tag: ["@pr", "@NFR-65"] },
      async ({ page }) => {
        await page.clock.install();
        const paths = new VaultPaths();
        paths.save("ACTIVE");
        await paths.start(page);
        await turnOnSetup(page);
        await useTestCode(page);
        await page.goto("/setup");
        await openVault(page);
        await press(page, words.show);
        await press(page, words.done);
        await expect(stepHeading(page, words.type)).toBeVisible();

        const first = page.getByRole("textbox", { name: words.first });
        await first.focus();
        await page.keyboard.type(TESTED_CODE);
        await press(page, words.check);
        await expect(page.getByRole("main")).toContainText(words.wrong);
        // The component library speaks a busy button in an element of its own for 7 seconds.
        await page.clock.runFor("10");
        expect(await pageFaults(page, "P02")).toEqual([]);

        await page.getByRole("textbox").evaluateAll((all) => {
          for (const each of all) (each as HTMLInputElement).value = "";
        });
        await first.focus();
        await page.keyboard.type(TESTED_KEY);
        await press(page, words.check);
        await expect(stepHeading(page, words.warning)).toBeVisible();
        await page.clock.runFor("10");
        expect(await pageFaults(page, "P02")).toEqual([]);
      },
    );
  });
}
