import type { Locator, Page } from "@playwright/test";
import { expect, test } from "../../fixtures/listeners.ts";
import {
  keyFields,
  newCodeField,
  openKeyCheck,
  openVault,
  press,
  roomAboveBar,
  showCode,
  stepHeading,
  TESTED_KEY,
  turnOnSetup,
  useTestCode,
  VaultPaths,
} from "./setup.ts";

// The reference pictures are 900 px high or more. Here the window is a small laptop and a phone.

const WINDOWS = [
  { width: 1280, height: 720 },
  { width: 390, height: 844 },
];

/** True if the whole box with its words is in the window, and nothing lies over it. */
function isInView(box: Locator): Promise<boolean> {
  return box.evaluate((input: HTMLInputElement) => {
    // The input itself is hidden. Its label draws the box.
    const label = input.labels?.[0];
    if (label === undefined) throw new Error("The box has another build.");
    const { left, top, bottom, height } = label.getBoundingClientRect();
    const hit = document.elementFromPoint(left + 8, top + height / 2);
    return top >= 0 && bottom <= window.innerHeight && label.contains(hit);
  });
}

async function atTheTop(page: Page, size: (typeof WINDOWS)[number]) {
  await page.setViewportSize(size);
  await page.evaluate(() => {
    window.scrollTo(0, 0);
  });
}

async function openWarning(page: Page): Promise<void> {
  const paths = new VaultPaths();
  paths.save("ACTIVE");
  await paths.start(page);
  await turnOnSetup(page);
  await useTestCode(page);
  await page.goto("/setup");
  await openVault(page);
  await openKeyCheck(page);
  await keyFields(page).first().focus();
  await page.keyboard.type(TESTED_KEY);
  await press(page, "Check the key");
  await expect(stepHeading(page, /^If you lose all keys/)).toBeVisible();
}

test(
  "the box of the last step is in view on a low window, in both languages",
  { tag: ["@pr", "@NFR-65"] },
  async ({ page }) => {
    await openWarning(page);
    for (const [language, words] of [
      ["English", "I understand this"],
      ["Deutsch", "Ich habe das verstanden"],
    ] as const) {
      await page.getByRole("button", { name: language, exact: true }).click();
      const box = page.getByRole("checkbox", { name: words, exact: true });
      await expect(box).toHaveCount(1);
      for (const size of WINDOWS) {
        await atTheTop(page, size);
        expect(await isInView(box)).toBe(true);
      }
    }
  },
);

test(
  "the bar does not lie over the new code on a low window",
  { tag: ["@pr", "@NFR-65"] },
  async ({ page }) => {
    await new VaultPaths().start(page);
    await turnOnSetup(page);
    await useTestCode(page);
    await page.goto("/setup");
    await showCode(page);
    for (const size of WINDOWS) {
      await atTheTop(page, size);
      expect(await roomAboveBar(newCodeField(page))).toBeGreaterThanOrEqual(16);
    }
  },
);
