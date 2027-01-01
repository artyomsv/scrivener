import type { Page } from "@playwright/test";
import { accessibilityFaults } from "../../fixtures/accessibility.ts";
import { expect, expectRefusal, test } from "../../fixtures/listeners.ts";
import { compareWithReference } from "../../fixtures/reference.ts";
import { SENTENCE } from "./welcome.ts";

// Screen X7 (part 08, section 14.7): a first file of the app does not come, or the
// program fails before the first page.

// See startPageAxe.spec.ts.
test.use({ trace: "off" });
test.use({ locale: "en-GB" });

const TAGS = { tag: ["@pr", "@NFR-65"] };
const TEXTS = /\/assets\/en-[^/]*\.js$/;
const FIRST_SCRIPT = /\/assets\/index-[^/]*\.js$/;

const headingOf = (page: Page) =>
  page.getByRole("heading", { name: "The app does not load." });
const buttonOf = (page: Page) => page.getByRole("link", { name: "Load again" });

async function breakFile(page: Page, file: RegExp): Promise<void> {
  expectRefusal(page, { path: file, status: 404 });
  await page.route(file, (route) => route.fulfill({ status: 404 }));
}

/** Moves only the clock of the text, and gives its delay. */
async function endTheWait(page: Page): Promise<number> {
  return page.evaluate(() => {
    const [wait] = document.getAnimations();
    const delay = wait?.effect?.getComputedTiming().delay ?? 0;
    if (wait !== undefined) wait.currentTime = delay;
    return delay;
  });
}

async function expectTheApp(page: Page): Promise<void> {
  await expect(page.getByRole("heading", { level: 1 })).toHaveText(SENTENCE.en);
  await expect(page).toHaveTitle(/^Welcome - /);
  for (const name of ["The app does not load.", "Load again"]) {
    for (const role of ["heading", "link"] as const) {
      const left = page.getByRole(role, { name, includeHidden: true });
      await expect(left).toHaveCount(0);
    }
  }
}

test(
  "a broken text file: the page says so, and loads again",
  TAGS,
  async ({ page }) => {
    await breakFile(page, TEXTS);
    await page.goto("/welcome");
    await expect(headingOf(page)).toBeVisible();
    await expect(page).toHaveTitle(
      "Die App lädt nicht. The app does not load.",
    );
    await page.unroute(TEXTS);
    await buttonOf(page).press("Enter");
    await expectTheApp(page);
  },
);

test(
  "a held text file: the page says so after 10 seconds",
  TAGS,
  async ({ page }) => {
    const held = Promise.withResolvers<undefined>();
    await page.route(TEXTS, async (route) => {
      await held.promise;
      await route.continue();
    });
    await page.goto("/welcome", { waitUntil: "commit" });
    await expect(
      page.getByRole("heading", { level: 1, includeHidden: true }),
    ).toBeAttached();
    await expect(headingOf(page)).toBeHidden();
    // The style file can come after the text.
    await expect.poll(() => endTheWait(page)).toBe(10_000);
    await expect(headingOf(page)).toBeVisible();
    await expect(buttonOf(page)).toBeVisible();
    // It comes late, and the app takes the place.
    held.resolve(undefined);
    await expectTheApp(page);
  },
);

test(
  "without the first script, the page says so too",
  TAGS,
  async ({ page, browserName }) => {
    await breakFile(page, FIRST_SCRIPT);
    // WebKit can ask a second time for a script that it had asked for early.
    if (browserName === "webkit") {
      expectRefusal(page, { path: FIRST_SCRIPT, status: 404 });
    }
    await page.goto("/welcome");
    await expect(headingOf(page)).toBeHidden();
    await endTheWait(page);
    await expect(headingOf(page)).toBeVisible();
    await expect(page).toHaveTitle("Start");
    await page.unroute(FIRST_SCRIPT);
    await buttonOf(page).click();
    await expectTheApp(page);
  },
);

test(
  "a program that fails before the first page: the page says so after 10 seconds",
  TAGS,
  async ({ page }) => {
    await page.addInitScript(() => {
      const { languages } = navigator;
      Object.defineProperty(navigator, "languages", {
        get: () => {
          // theme.js reads them too, while the page still loads. The app starts after that.
          if (document.readyState === "loading") return languages;
          throw new Error("TEST-fault");
        },
      });
      // The listeners of each test would find the error. So it goes into the page, and not to the console.
      window.addEventListener("unhandledrejection", (event) => {
        event.preventDefault();
        document.documentElement.dataset["fault"] = String(event.reason);
      });
    });
    await page.goto("/welcome");
    const faultOf = () =>
      page.evaluate(() => document.documentElement.dataset["fault"]);
    await expect.poll(faultOf).toBe("Error: TEST-fault");
    await expect(headingOf(page)).toBeHidden();
    await expect.poll(() => endTheWait(page)).toBe(10_000);
    await expect(headingOf(page)).toBeVisible();
    await expect(buttonOf(page)).toBeVisible();
    await expect(page).toHaveTitle("Start");
  },
);

// The reference has no X7. X5 is the nearest one: it has one button too, "Load again".
test("T-REF-01 on X7", TAGS, async ({ page }) => {
  await breakFile(page, TEXTS);
  await page.goto("/welcome");
  await expect(headingOf(page)).toBeVisible();
  expect(await compareWithReference(page, "x5", "ready", "x7")).toEqual([
    "reference-x5-x7-desktop-light.png",
    "reference-x5-x7-desktop-dark.png",
    "reference-x5-x7-phone-light.png",
  ]);
});

test.describe(() => {
  test.use({ viewport: { width: 320, height: 568 } });

  test("T-A11-01, T-A11-03 and T-A11-05 on X7", TAGS, async ({ page }) => {
    await breakFile(page, TEXTS);
    await page.goto("/welcome");
    await expect(buttonOf(page)).toBeInViewport({ ratio: 1 });
    await page.evaluate(() => document.fonts.ready.then(() => null));
    expect(await accessibilityFaults(page)).toEqual([]);
  });
});
