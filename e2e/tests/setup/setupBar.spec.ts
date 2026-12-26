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

/** True if a click on the middle of the element reaches it, without scrolling. */
function isOnTop(element: Locator): Promise<boolean> {
  return element.evaluate((wanted) => {
    const { x, y, width, height } = wanted.getBoundingClientRect();
    const hit = document.elementFromPoint(x + width / 2, y + height / 2);
    return hit !== null && (wanted.contains(hit) || hit.contains(wanted));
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
      const label = page.getByText(words, { exact: true });
      for (const size of WINDOWS) {
        await atTheTop(page, size);
        await expect(label).toBeInViewport({ ratio: 1 });
        expect(await isOnTop(label)).toBe(true);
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
