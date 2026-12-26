import type { Page } from "@playwright/test";
import { pageFaults } from "../../fixtures/accessibility.ts";
import { expect, test } from "../../fixtures/listeners.ts";
import { codeField, enterTestCode, openUnlock, TOO_MANY } from "./unlock.ts";

// See startPageAxe.spec.ts.
test.use({ trace: "off" });

const WORDS = {
  en: {
    field: "Vault code",
    useKey: "Use the recovery key",
    typeKey: "Type the recovery key from your paper.",
    refused: "This key does not open your vault.",
    tooMany: "Possible again in 4 minutes.",
  },
  de: {
    field: "Tresorcode",
    useKey: "Wiederherstellungsschlüssel verwenden",
    typeKey: "Geben Sie den Wiederherstellungsschlüssel von Ihrem Papier ein.",
    refused: "Dieser Schlüssel öffnet Ihren Tresor nicht.",
    tooMany: "In 4 Minuten wieder möglich.",
  },
};

async function expectNoFaults(page: Page, sentence?: string): Promise<void> {
  if (sentence !== undefined) {
    await expect(page.getByRole("main")).toContainText(sentence);
    // The component library speaks a busy button in an element of its own for 7 seconds.
    await page.clock.runFor("10");
  }
  expect(await pageFaults(page, "P03")).toEqual([]);
}

for (const language of ["en", "de"] as const) {
  test.describe(() => {
    test.use({ locale: language === "en" ? "en-GB" : "de-CH" });
    const words = WORDS[language];

    test(
      `T-A11-01, T-A11-03 and T-A11-05 on the unlock page: ${language}`,
      { tag: ["@pr", "@NFR-65"] },
      async ({ page }) => {
        await page.clock.install();
        const paths = await openUnlock(page);
        const field = codeField(page, words.field);
        await expect(field).toBeFocused();
        await expectNoFaults(page);

        paths.refuseOnce({ code: "unlock_failed", status: 422 });
        await enterTestCode(field);
        await expectNoFaults(page, words.refused);

        paths.refuseOnce(TOO_MANY);
        await enterTestCode(field);
        await expectNoFaults(page, words.tooMany);

        await page.reload();
        await page
          .getByRole("button", { name: words.useKey, exact: true })
          .click();
        await expectNoFaults(page, words.typeKey);
      },
    );
  });
}
