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

test(
  "a held file: the page says so after 10 seconds, and a second press works",
  TAGS,
  async ({ page }) => {
    const held = Promise.withResolvers<undefined>();
    const asked = Promise.withResolvers<undefined>();
    await page.clock.install();
    await page.goto("/welcome");
    await catchFirstFile(page, "de", async (route) => {
      asked.resolve(undefined);
      await held.promise;
      await route.continue();
    });
    await buttonOf(page, "de").click();
    await asked.promise;
    await page.clock.fastForward(10_000);
    await expectTheProblem(page, "contentinfo");
    await expectEnglish(page);
    await buttonOf(page, "de").click();
    await expectGerman(page);
    // The first file comes at last, and nothing changes.
    const late = page.waitForResponse(textsOf("de"));
    held.resolve(undefined);
    await (await late).finished();
    await expectGerman(page);
  },
);
