import type { Page } from "@playwright/test";
import { axeFaults } from "../fixtures/axe.ts";
import { expect, test } from "../fixtures/listeners.ts";
import { PAGE, saveComparison, serveMock, VIEWS } from "./page.ts";

// The error screens X1 to X6 and the error boundaries (part 08, sections 2.5 and 14.7). The listeners
// of "test" make a test red if one line is in the console, so also if an error is written there.

const MARKER = "CANARY-";

const SCREENS = [
  ["x1", "The app cannot reach the server."],
  ["x2", "The service is not ready."],
  ["x3", "The login service does not answer."],
  ["x4", "Something went wrong in this page."],
  ["x5", "A new version is available."],
  ["x6", "This browser cannot open your vault."],
] as const;
/** No picture in design/reference. */
const ROUTE = ["route", "This page cannot be shown."] as const;

async function openScreen(
  page: Page,
  id: string,
  { theme = "light", language = "en" } = {},
) {
  await page.emulateMedia({ reducedMotion: "reduce" });
  await page.goto(`${PAGE}#${id}`);
  await page.evaluate(
    ([chosenTheme, chosenLanguage]) => {
      localStorage.setItem("docvault.theme", chosenTheme);
      localStorage.setItem("docvault.lang", chosenLanguage);
    },
    [theme, language] as const,
  );
  await page.reload();
  await expect(page.getByRole("heading", { level: 1 })).toBeVisible();
  await page.evaluate(() => document.fonts.ready.then(() => null));
}

for (const { name, theme, width, height } of VIEWS) {
  for (const [id, title] of SCREENS) {
    test(`T-REF-01 ${id} beside the reference: ${name}`, async ({ page }) => {
      await page.setViewportSize({ width, height });
      await openScreen(page, id, { theme });
      await expect(
        page.getByRole("heading", { level: 1, name: title }),
      ).toBeFocused();
      const built = await page.screenshot({ fullPage: true });
      // The address of design/reference/make.mjs
      await serveMock(page);
      await page.goto(`/mock/desk/index.html?app=1&theme=${theme}#${id}`);
      await expect(
        page.getByRole("heading", { level: 1, name: title }),
      ).toBeVisible();
      await page.evaluate(() => document.fonts.ready.then(() => null));
      const mock = await page.screenshot({ fullPage: true });
      await saveComparison(page, `compare-${id}-${name}`, [mock, built]);
    });
  }
}

for (const theme of ["light", "dark"] as const) {
  for (const language of ["en", "de"] as const) {
    for (const [id] of [...SCREENS, ROUTE]) {
      test(
        `T-A11-08 axe finds no fault on ${id}: ${theme} ${language}`,
        { tag: "@NFR-65" },
        async ({ page }) => {
          await openScreen(page, id, { theme, language });
          expect(await page.evaluate(() => document.documentElement.lang)).toBe(
            language,
          );
          expect(await axeFaults(page)).toEqual([]);
        },
      );
    }
  }
}

for (const [id] of [...SCREENS, ROUTE]) {
  test(
    `${id} needs no scrolling to the side at 320 px`,
    { tag: "@NFR-65" },
    async ({ page }) => {
      await page.setViewportSize({ width: 320, height: 568 });
      await openScreen(page, id, { language: "de" });
      const tooWide = await page.evaluate(
        () =>
          document.documentElement.scrollWidth -
          document.documentElement.clientWidth,
      );
      expect(tooWide).toBe(0);
      // The screen itself cuts what is too wide, so look at the words too.
      const cut = await page
        .getByRole("heading", { level: 1 })
        .evaluate((heading) => heading.scrollWidth - heading.clientWidth);
      expect(cut).toBe(0);
    },
  );
}

/** Each place of the browser where a text of an error could stay. */
async function placesOf(page: Page): Promise<string> {
  const inside = await page.evaluate(() =>
    [
      document.documentElement.outerHTML,
      document.title,
      JSON.stringify(history.state),
      JSON.stringify(localStorage),
      JSON.stringify(sessionStorage),
    ].join("\n"),
  );
  return `${page.url()}\n${inside}`;
}

function lineOf(page: Page, text: string) {
  return page.getByRole("paragraph").filter({ hasText: text });
}

for (const id of ["x4", "x5", "route"]) {
  test(`the text of an error is in no place of the page: ${id}`, async ({
    page,
  }) => {
    await openScreen(page, id);
    expect(await placesOf(page)).not.toContain(MARKER);
  });
}

test("X4 names the facts for support and says when the lock failed", async ({
  page,
}) => {
  await openScreen(page, "x4");
  // After "Lock now" comes the row "Details".
  await page.getByRole("button", { name: "Lock now" }).focus();
  await page.keyboard.press("Tab");
  await page.keyboard.press("Enter");
  await expect(page.getByRole("definition")).toHaveText([
    "P06",
    "—",
    "TEST-0.0.1",
    "Error",
  ]);
  await page.getByRole("button", { name: "Lock now" }).click();
  await expect(page.getByRole("alert")).toContainText(
    "Your vault could not be locked.",
  );
});

test("an error in one part leaves the other parts usable", async ({ page }) => {
  await openScreen(page, "panel");
  await expect(lineOf(page, "TEST part works")).toBeVisible();
  await page.getByRole("button", { name: "Break the part" }).click();
  await expect(
    page.getByRole("heading", { name: "This part cannot be shown." }),
  ).toBeVisible();
  await page.getByRole("button", { name: "Press the other part" }).click();
  await expect(lineOf(page, "TEST presses: 1")).toBeVisible();
  expect(await placesOf(page)).not.toContain(MARKER);
});

test("the first Tab goes to the first button", async ({ page }) => {
  await openScreen(page, "x4");
  await page.keyboard.press("Tab");
  await expect(page.getByRole("button", { name: "Load again" })).toBeFocused();
});
