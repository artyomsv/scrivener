import { expect, test } from "../fixtures/listeners.ts";
import {
  clickChoice,
  compareWithMock,
  open,
  PAGE,
  PICTURES,
  shownChoice,
  VIEWS,
} from "./page.ts";

for (const { name, theme, width, height } of VIEWS) {
  for (const language of ["en", "de"]) {
    test(`picture of the page: ${name} ${language}`, async ({ page }) => {
      await page.setViewportSize({ width, height });
      await open(page, theme, language);
      await page.screenshot({
        path: `${PICTURES}/page-${name}-${language}.png`,
        fullPage: true,
      });
    });
  }

  for (const [title, mockTitle, id] of [
    ["Buttons and links", "Buttons and links", "buttons"],
    ["Icons", "Icons and logo", "icons"],
    ["Tables", "Tabs, table, pager, menu, disclosure", "tables"],
  ] as const) {
    test(`T-REF-01 ${title} beside the mock-up: ${name}`, async ({ page }) => {
      await page.setViewportSize({ width, height });
      await compareWithMock(page, theme, `compare-${id}-${name}`, {
        built: title,
        mock: mockTitle,
      });
    });
  }
}

test("a button that is off gets the focus and says its reason", async ({
  page,
}) => {
  await open(page, "light", "en");
  const part = page.getByRole("region", { name: "Buttons and links" });
  const off = part.getByRole("button", { name: "Save", exact: true });
  await part.getByRole("button", { name: "More" }).focus();
  await page.keyboard.press("Tab");
  await expect(off).toBeFocused();
  await expect(off).toHaveAttribute("aria-disabled", "true");
  await expect(off).toHaveAccessibleDescription(
    "New keys are being set. Try again in a few minutes.",
  );
  await expect(off).toHaveCSS("outline-width", "3px");
  await expect(off).toHaveCSS("outline-color", "rgb(0, 56, 255)");
  await part.getByRole("button", { name: "Check" }).hover();
  await part.screenshot({ path: `${PICTURES}/hover-and-focus.png` });
});

test("the page keeps only its fixed names in the browser", async ({ page }) => {
  await page.goto(PAGE);
  for (const [theme, language] of [
    ["dark", "de"],
    ["light", "en"],
    ["dark", "de"],
  ] as const) {
    await clickChoice(page, theme, language);
    await expect(shownChoice(page)).toHaveText(
      `Theme: ${theme}. Language: ${language}.`,
    );
  }
  await page.reload();
  await expect(shownChoice(page)).toHaveText("Theme: dark. Language: de.");
  const names = await page.evaluate(() => [
    ...Object.keys(localStorage).sort(),
    ...Object.keys(sessionStorage),
  ]);
  expect(names).toEqual(["docvault.lang", "docvault.theme"]);
});

test("German fits on a page of 320 px", async ({ page }) => {
  await page.setViewportSize({ width: 320, height: 640 });
  await open(page, "light", "de");
  const width = await page.evaluate(() => document.documentElement.scrollWidth);
  expect(width).toBeLessThanOrEqual(320);
});
