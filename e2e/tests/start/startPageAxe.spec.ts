import type { Page } from "@playwright/test";
import { axeFaults } from "../../fixtures/axe.ts";
import { expect, test } from "../../fixtures/listeners.ts";
import { breakLoginService, openWithReason, SENTENCE } from "./welcome.ts";

// A trace would hold the program of axe with its foreign addresses, and then ci/report-guard.sh
// stops the upload of all reports. The message of a red test names the rule and the element.
test.use({ trace: "off" });

/**
 * How each state of the page is opened. The other two messages look like LOGIN_ENDED and have less text.
 * One test looks at both themes, because CI repeats each test 10 times in max 180 seconds.
 */
const STATES = {
  "no message": (page: Page) => page.goto("/"),
  LOGIN_ENDED: (page: Page) => openWithReason(page, "LOGIN_ENDED"),
  "login service down": async (page: Page) => {
    await breakLoginService(page);
    await page.goto("/welcome");
  },
};

const BUTTONS = {
  en: { login: "Log in", again: "Try again" },
  de: { login: "Anmelden", again: "Erneut versuchen" },
};

/** How many parts are wider than the page. The page cuts the drawing, so look at the words too. */
async function tooWide(page: Page): Promise<number> {
  const cut = await page
    .getByRole("heading")
    .evaluateAll(
      (headings) =>
        headings.filter((each) => each.scrollWidth > each.clientWidth).length,
    );
  const isWide = await page.evaluate(() => {
    const { scrollWidth, clientWidth } = document.documentElement;
    return scrollWidth > clientWidth;
  });
  return cut + Number(isWide);
}

for (const [state, open] of Object.entries(STATES)) {
  for (const language of ["en", "de"] as const) {
    test.describe(() => {
      test.use({
        locale: language === "en" ? "en-GB" : "de-CH",
        // The smallest phone of part 08.
        viewport: { width: 320, height: 568 },
      });

      test(
        `T-A11-01 and T-A11-03 at 320 x 568 px: ${state} ${language}`,
        { tag: ["@pr", "@NFR-65"] },
        async ({ page }) => {
          // Else axe can see half a change of a colour.
          await page.emulateMedia({
            colorScheme: "light",
            reducedMotion: "reduce",
          });
          await open(page);
          const { login, again } = BUTTONS[language];
          const button =
            state === "login service down"
              ? page.getByRole("button", { name: again })
              : page.getByRole("link", { name: login });
          await expect(button).toBeVisible();
          await expect(page.getByRole("heading", { level: 1 })).toHaveText(
            SENTENCE[language],
          );
          await page.evaluate(() => document.fonts.ready.then(() => null));
          await expect(button).toBeInViewport({ ratio: 1 });
          expect(await tooWide(page)).toBe(0);
          expect(await axeFaults(page)).toEqual([]);
          await page.emulateMedia({ colorScheme: "dark" });
          expect(await axeFaults(page)).toEqual([]);
        },
      );
    });
  }
}
