import { pageFaults } from "../../fixtures/accessibility.ts";
import { compareWithReference } from "../../fixtures/reference.ts";
import { expect, test } from "../../fixtures/vaultCode.ts";
import {
  newCodeField,
  press,
  showCode,
  turnOnSetup,
  VaultPaths,
} from "./setup.ts";

// "Stop and continue later" logs the user out, so it asks first. setupContinue.spec.ts really logs out.

const WORDS = {
  en: {
    read: "I have read this",
    show: "Show my vault code",
    later: "Stop and continue later",
    lost: "Your vault code is not tested, so it is lost.",
  },
  de: {
    read: "Ich habe das gelesen",
    show: "Meinen Tresorcode anzeigen",
    later: "Aufhören und später weitermachen",
    lost: "Ihr Tresorcode ist nicht geprüft und geht deshalb verloren.",
  },
};

test(
  "with the code on the page, the logout asks first, with the keyboard only",
  { tag: ["@pr", "@no-repeat", "@NFR-65"] },
  async ({ page, vaultCode }) => {
    await new VaultPaths().start(page);
    await turnOnSetup(page);
    await page.goto("/setup");
    await showCode(page);
    await vaultCode.readFrom(newCodeField(page));

    const later = page.getByRole("button", { name: WORDS.en.later });
    const dialog = page.getByRole("dialog", { name: `${WORDS.en.later}?` });
    await later.focus();
    await page.keyboard.press("Enter");
    await expect(dialog.getByRole("heading")).toBeFocused();
    await expect(dialog).toContainText("This logs you out.");
    await expect(dialog).toContainText(WORDS.en.lost);
    await page.keyboard.press("Escape");
    await expect(dialog).toHaveCount(0);
    await expect(later).toBeFocused();

    await page.keyboard.press("Enter");
    await dialog.getByRole("button", { name: "Stay here" }).press("Enter");
    await expect(dialog).toHaveCount(0);
    // The code is still there, and the set-up goes on with it.
    expect(await vaultCode.places()).toContain("field");
    await press(page, "I have saved the code");
    await expect(
      page.getByRole("heading", { name: "Enter the code that you saved" }),
    ).toBeFocused();
  },
);

for (const language of ["en", "de"] as const) {
  test.describe(() => {
    test.use({ locale: language === "en" ? "en-GB" : "de-CH" });
    const { read, show, later, lost } = WORDS[language];

    test(
      `T-REF-01, T-A11-01, T-A11-03 and T-A11-05 on the question before the logout: ${language}`,
      { tag: ["@pr", "@NFR-65"] },
      async ({ page }) => {
        await page.clock.install();
        await new VaultPaths().start(page);
        await turnOnSetup(page);
        await page.goto("/setup");
        await press(page, read);
        await press(page, show);
        await press(page, later);
        await expect(page.getByRole("dialog")).toContainText(lost);
        const files = await compareWithReference(
          page,
          "leave-unsaved",
          "dialog",
          `stop-setup-${language}`,
        );
        expect(files).toHaveLength(2);
        // The component library speaks a busy button in an element of its own for 7 seconds.
        await page.clock.runFor("10");
        expect(await pageFaults(page, "P02")).toEqual([]);
      },
    );
  });
}
