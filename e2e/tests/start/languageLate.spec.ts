import type { Page } from "@playwright/test";
import { expect, test } from "../../fixtures/listeners.ts";
import {
  breakFirstFile,
  buttonOf,
  catchFirstFile,
  expectTheProblem,
  PROBLEM,
  textsOf,
} from "./languageLate.ts";
import { SENTENCE } from "./welcome.ts";

test.use({ locale: "en-GB" });

const TAGS = { tag: ["@pr", "@NFR-65"] };

const languageOf = (page: Page) =>
  page.evaluate(() => document.documentElement.lang);

const stored = (page: Page) =>
  page.evaluate(() => localStorage.getItem("docvault.lang"));

async function expectEnglish(page: Page): Promise<void> {
  await expect(page.getByRole("heading", { level: 1 })).toHaveText(SENTENCE.en);
  expect(await languageOf(page)).toBe("en");
  expect(await stored(page)).toBeNull();
}

async function expectGerman(page: Page): Promise<void> {
  await expect(page.getByRole("heading", { level: 1 })).toHaveText(SENTENCE.de);
  expect(await languageOf(page)).toBe("de");
  await expect(page.getByRole("contentinfo")).not.toContainText(PROBLEM.de);
  await expect.poll(() => stored(page)).toBe("de");
}

test(
  "a broken file: the page says so, and a second press works",
  TAGS,
  async ({ page }) => {
    await page.goto("/welcome");
    await breakFirstFile(page, "de");
    await buttonOf(page, "de").click();
    await expectTheProblem(page, "contentinfo");
    await expectEnglish(page);
    await buttonOf(page, "de").press("Enter");
    await expectGerman(page);
  },
);

/** The first file with the German texts waits until the test lets it go. */
async function holdFirstFile(page: Page) {
  const held = Promise.withResolvers<undefined>();
  const asked = Promise.withResolvers<undefined>();
  await catchFirstFile(page, "de", async (route) => {
    asked.resolve(undefined);
    await held.promise;
    await route.continue();
  });
  return {
    asked: asked.promise,
    /** Returns when the file is in the browser. */
    async letGo(): Promise<void> {
      const late = page.waitForResponse(textsOf("de"));
      held.resolve(undefined);
      await (await late).finished();
    },
  };
}

test(
  "a held file: the page says so after 10 seconds, and a second press works",
  TAGS,
  async ({ page }) => {
    await page.clock.install();
    await page.goto("/welcome");
    const file = await holdFirstFile(page);
    await buttonOf(page, "de").click();
    await file.asked;
    await page.clock.fastForward(10_000);
    await expectTheProblem(page, "contentinfo");
    await expectEnglish(page);
    await buttonOf(page, "de").click();
    await expectGerman(page);
    await file.letGo();
    await expectGerman(page);
  },
);

test(
  "a held file that comes after the 10 seconds changes nothing",
  TAGS,
  async ({ page }) => {
    await page.clock.install();
    await page.goto("/welcome");
    const file = await holdFirstFile(page);
    await buttonOf(page, "de").click();
    await file.asked;
    await page.clock.fastForward(10_000);
    await expectTheProblem(page, "contentinfo");
    // Nobody presses again, and the first file comes at last.
    await file.letGo();
    // No state of the page tells that the app has its texts now. So the page gets 2 seconds to turn German.
    const german = expect(page.getByRole("heading", { level: 1 })).toHaveText(
      SENTENCE.de,
      { timeout: 2000 },
    );
    await expect(german).rejects.toThrow();
    await expectTheProblem(page, "contentinfo");
    await expectEnglish(page);
  },
);

test(
  "two presses before the text: the press after it reads the second copy",
  TAGS,
  async ({ page }) => {
    await page.clock.install();
    await page.goto("/welcome");
    const file = await holdFirstFile(page);
    await buttonOf(page, "de").click();
    await file.asked;
    await page.clock.fastForward(3000);
    // Both presses wait for the same file.
    await buttonOf(page, "de").click();
    await page.clock.fastForward(10_000);
    await expectTheProblem(page, "contentinfo");
    await expectEnglish(page);
    // The first copy still hangs, so only the second one can bring the German texts.
    await buttonOf(page, "de").click();
    await expectGerman(page);
    await file.letGo();
    await expectGerman(page);
  },
);
