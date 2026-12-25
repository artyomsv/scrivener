import type { Page } from "@playwright/test";
import { axeFaults } from "../../fixtures/axe.ts";
import { expect, test } from "../../fixtures/listeners.ts";
import { breakLoginService, openWithReason, SENTENCE } from "./welcome.ts";

// A trace would hold the program of axe with its foreign addresses, and then ci/report-guard.sh
// stops the upload of all reports. The message of a red test names the rule and the element.
test.use({ trace: "off" });

const TAGS = { tag: ["@pr", "@NFR-65"] };

/** Each state of the page with the words of its main button. */
const STATES = {
  "no message": (page: Page) => page.goto("/"),
  LOGIN_ENDED: (page: Page) => openWithReason(page, "LOGIN_ENDED"),
  LOGGED_OUT: (page: Page) => openWithReason(page, "LOGGED_OUT"),
  ACCOUNT_DELETED: (page: Page) => openWithReason(page, "ACCOUNT_DELETED"),
  "login service down": async (page: Page) => {
    await breakLoginService(page);
    await page.goto("/welcome");
  },
};

const BUTTONS = {
  en: { login: "Log in", again: "Try again" },
  de: { login: "Anmelden", again: "Erneut versuchen" },
};

for (const [state, open] of Object.entries(STATES)) {
  for (const language of ["en", "de"] as const) {
    const { login, again } = BUTTONS[language];
    const isDown = state === "login service down";

    test.describe(() => {
      test.use({
        locale: language === "en" ? "en-GB" : "de-CH",
        // The smallest phone of part 08.
        viewport: { width: 320, height: 568 },
      });

      test(
        `T-A11-03 the button is visible at 320 x 568 px: ${state} ${language}`,
        TAGS,
        async ({ page }) => {
          await open(page);
          const button = isDown
            ? page.getByRole("button", { name: again })
            : page.getByRole("link", { name: login });
          await expect(button).toBeVisible();
          await expect(page.getByRole("heading", { level: 1 })).toHaveText(
            SENTENCE[language],
          );
          await page.evaluate(() => document.fonts.ready.then(() => null));
          await expect(button).toBeInViewport({ ratio: 1 });
          const tooWide = await page.evaluate(() => {
            const { scrollWidth, clientWidth } = document.documentElement;
            return scrollWidth - clientWidth;
          });
          expect(tooWide).toBe(0);
          // The page cuts the drawing, so look at the words too.
          const cut = await page
            .getByRole("heading")
            .evaluateAll(
              (headings) =>
                headings.filter(
                  ({ scrollWidth, clientWidth }) => scrollWidth > clientWidth,
                ).length,
            );
          expect(cut).toBe(0);
        },
      );

      for (const theme of ["light", "dark"] as const) {
        test(
          `T-A11-01 axe finds nothing: ${state} ${theme} ${language}`,
          TAGS,
          async ({ page }) => {
            await page.emulateMedia({ colorScheme: theme });
            await open(page);
            await expect(
              isDown
                ? page.getByRole("button", { name: again })
                : page.getByRole("link", { name: login }),
            ).toBeVisible();
            expect(await axeFaults(page)).toEqual([]);
          },
        );
      }
    });
  }
}
