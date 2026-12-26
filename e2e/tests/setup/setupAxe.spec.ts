import path from "node:path";
import type { Page } from "@playwright/test";
import { pageFaults } from "../../fixtures/accessibility.ts";
import { expect, test } from "../../fixtures/listeners.ts";
import { takePicture } from "../../fixtures/picture.ts";
import { showWholePage } from "../../fixtures/reference.ts";
import { roomAboveBar, turnOnSetup, useTestCode, VaultPaths } from "./setup.ts";

const PICTURES = path.join(import.meta.dirname, "../../test-results/pictures");

// See startPageAxe.spec.ts.
test.use({ trace: "off" });

const WORDS = {
  en: {
    read: "I have read this",
    show: "Show my vault code",
    field: "New vault code",
    start: "What happens with your papers",
    save: "Save the code that opens your vault",
    gone: "Your code cannot be shown again",
  },
  de: {
    read: "Ich habe das gelesen",
    show: "Meinen Tresorcode anzeigen",
    field: "Neuer Tresorcode",
    start: "Was mit Ihren Unterlagen geschieht",
    save: "Speichern Sie den Code, der Ihren Tresor öffnet",
    gone: "Ihr Code kann nicht noch einmal gezeigt werden",
  },
};
type Words = (typeof WORDS)["en"];

async function pressShow(page: Page, { show, field }: Words) {
  await page.getByRole("button", { name: show }).click();
  await expect(page.getByLabel(field, { exact: true })).toBeVisible();
  // The component library speaks a busy button in an element of its own, and empties it after 7 seconds.
  // Until then it names a button that is not on the page any more.
  await page.clock.runFor("10");
}

/** On the smallest phone the help text has the most lines. Leaves a picture for a person. */
async function expectRoomAboveBar(page: Page, { field }: Words, name: string) {
  const code = page.getByLabel(field, { exact: true });
  await page.setViewportSize({ width: 320, height: 568 });
  // At the start of the page the bar lies over the form, so the test can see it.
  await page.evaluate(() => {
    window.scrollTo(0, 0);
  });
  expect(await roomAboveBar(code)).toBeLessThan(0);
  await page.evaluate(() => {
    window.scrollTo(0, document.documentElement.scrollHeight);
  });
  expect(await roomAboveBar(code)).toBeGreaterThanOrEqual(16);
  await showWholePage(page);
  await takePicture(page, { path: path.join(PICTURES, name), scale: "css" });
}

async function expectNoFaults(page: Page, heading: string): Promise<void> {
  await expect(
    page.getByRole("heading", { level: 2, name: heading }),
  ).toBeVisible();
  expect(await pageFaults(page, "P02")).toEqual([]);
}

for (const language of ["en", "de"] as const) {
  test.describe(() => {
    test.use({ locale: language === "en" ? "en-GB" : "de-CH" });
    const words = WORDS[language];

    test(
      `T-A11-01, T-A11-03 and T-A11-05 on the steps of the set-up: ${language}`,
      { tag: ["@pr", "@NFR-65"] },
      async ({ page }) => {
        await new VaultPaths().start(page);
        await turnOnSetup(page);
        await useTestCode(page);
        await page.clock.install();
        await page.goto("/setup");
        await expectNoFaults(page, words.start);
        await page.getByRole("button", { name: words.read }).click();
        await expectNoFaults(page, words.save);
        await pressShow(page, words);
        await expectRoomAboveBar(
          page,
          words,
          `p02-code-shown-320-${language}.png`,
        );
        await expectNoFaults(page, words.save);
      },
    );

    test(
      `T-A11-01, T-A11-03 and T-A11-05 on the set-up without its code: ${language}`,
      { tag: ["@pr", "@NFR-65"] },
      async ({ page }) => {
        await new VaultPaths(true).start(page);
        await turnOnSetup(page);
        await page.goto("/setup");
        await expectNoFaults(page, words.gone);
      },
    );
  });
}
