import { pageFaults } from "../../fixtures/accessibility.ts";
import { expect, expectRefusal, test } from "../../fixtures/listeners.ts";
import { KeysVault, openKeys } from "./keys.ts";

// See startPageAxe.spec.ts.
test.use({ trace: "off" });

const TAGS = { tag: ["@pr", "@NFR-65"] };
const SMALL = { width: 320, height: 568 };

const WORDS = {
  en: {
    ready: "2 keys open your vault now",
    damaged: "The name cannot be read.",
    unfinished: "Your new vault code is not finished.",
    locked: "Unlock to see names and change keys.",
    error: "The keys cannot be shown.",
    code: /^Vault code/,
    rename: "Change the name",
    field: /^Name/,
    all: "All settings",
    topics: "Topics",
  },
  de: {
    ready: "2 Schlüssel öffnen jetzt Ihren Tresor",
    damaged: "Der Name kann nicht gelesen werden.",
    unfinished: "Ihr neuer Tresorcode ist nicht fertig.",
    locked: "Entsperren Sie den Tresor",
    error: "Die Schlüssel können nicht angezeigt werden.",
    code: /^Tresorcode/,
    rename: "Namen ändern",
    field: /^Name/,
    all: "Alle Einstellungen",
    topics: "Themen",
  },
};

for (const language of ["en", "de"] as const) {
  test.describe(() => {
    test.use({ locale: language === "en" ? "en-GB" : "de-CH" });
    const words = WORDS[language];

    for (const state of [
      "ready",
      "damaged",
      "unfinished",
      "locked",
      "error",
    ] as const) {
      test(
        `T-A11-01, T-A11-03 and T-A11-05 on the page of the keys, ${state}: ${language}`,
        TAGS,
        async ({ page }) => {
          const vault = new KeysVault();
          vault.state = state;
          await vault.start(page);
          if (state === "error") {
            expectRefusal(page, { path: /^\/api\/vault$/, status: 500 });
          }
          await openKeys(page);
          await expect(page.getByRole("main")).toContainText(words[state]);
          expect(await pageFaults(page, "P23")).toEqual([]);
        },
      );
    }

    test(
      `T-A11-01, T-A11-03 and T-A11-05 on one key, its name and the topics: ${language}`,
      TAGS,
      async ({ page }) => {
        const vault = new KeysVault();
        vault.state = "named";
        await vault.start(page);
        await page.setViewportSize(SMALL);
        await openKeys(page);
        await page.getByRole("button", { name: words.code }).click();
        await page.getByRole("button", { name: words.rename }).click();
        await expect(
          page.getByRole("textbox", { name: words.field }),
        ).toBeFocused();
        expect(await pageFaults(page, "P23")).toEqual([]);

        await page.reload();
        await page.getByRole("button", { name: words.all }).click();
        await expect(
          page.getByRole("heading", { level: 2, name: words.topics }),
        ).toBeFocused();
        expect(await pageFaults(page, "P23")).toEqual([]);
      },
    );
  });
}
