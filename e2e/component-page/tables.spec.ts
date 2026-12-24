import { AxeBuilder } from "@axe-core/playwright";
import type { Page } from "@playwright/test";
import { expect, test } from "../fixtures/listeners.ts";

const PICTURES = "component-page/test-results/pictures";
const WIDTHS = [
  { name: "desktop", width: 1280 },
  { name: "phone", width: 320 },
] as const;

async function open(page: Page, width: number, theme = "light", lang = "en") {
  await page.setViewportSize({ width, height: 900 });
  await page.emulateMedia({ reducedMotion: "reduce" });
  await page.goto("/component-page/components.html");
  await page.getByRole("button", { name: `Theme ${theme}` }).click();
  await page.getByRole("button", { name: `Language ${lang}` }).click();
  await page.mouse.move(0, 0);
  return page.getByRole("region", { name: "Tables", exact: true });
}

test("a table sorts, selects and turns its page with the keyboard only", async ({
  page,
}) => {
  const part = await open(page, 1280);
  const table = part.getByRole("table", { name: "TEST papers" });
  const names = table.getByRole("rowheader");
  const all = table.getByRole("checkbox", { name: "Select all" });
  const name = table.getByRole("columnheader", { name: "Name" });
  await expect(name).toHaveAttribute("aria-sort", "ascending");

  await all.focus();
  await page.keyboard.press("Tab");
  await expect(table.getByRole("button", { name: "Name" })).toBeFocused();
  await expect(names.first()).toHaveText("TEST-Paper-1.pdf");
  await page.keyboard.press("Enter");
  await expect(name).toHaveAttribute("aria-sort", "descending");
  await expect(names.first()).toHaveText("TEST-Paper-8.pdf");
  await expect(part).toContainText("Sorted by Name, descending");
  await expect(table.getByRole("button", { name: "Name" })).toBeFocused();

  await page.keyboard.press("Tab");
  await page.keyboard.press("Tab");
  const first = table.getByRole("checkbox", {
    name: "Select TEST-Paper-8.pdf",
  });
  await expect(first).toBeFocused();
  await expect(first).toHaveCSS("outline-width", "3px");
  await page.keyboard.press("Space");
  await expect(first).toBeChecked();
  await expect(all).toBeChecked({ indeterminate: true });
  await part.screenshot({ path: `${PICTURES}/table-keyboard.png` });

  const next = part.getByRole("button", { name: "Next" });
  await next.focus();
  await page.keyboard.press("Enter");
  await expect(part.getByRole("navigation", { name: "Pages" })).toContainText(
    "2 of 2",
  );
  await expect(names.first()).toHaveText("TEST-Paper-2.pdf");
  await expect(next).toBeFocused();
  await expect(next).toHaveAccessibleDescription("2 of 2");
});

test("at 320 px a table is a list of cards without sideways scrolling", async ({
  page,
}) => {
  const part = await open(page, 320, "light", "de");
  const cards = part
    .getByRole("list", { name: "TEST papers" })
    .getByRole("listitem");
  await expect(cards).toHaveCount(6);
  await expect(page.getByRole("table")).toHaveCount(0);
  const isWider = () =>
    page.evaluate(() => document.documentElement.scrollWidth > innerWidth);
  expect(await isWider()).toBe(false);

  await part.getByRole("button", { name: "Year" }).focus();
  await page.keyboard.press("Enter");
  await expect(cards.first()).toContainText("TEST-Paper-4.pdf");
  await expect(part).toContainText("Sortiert nach Year, aufsteigend");
  const box = cards.first().getByRole("checkbox");
  await box.focus();
  await page.keyboard.press("Space");
  await expect(box).toBeChecked();
  await part.screenshot({ path: `${PICTURES}/cards-320.png` });

  // The same page with more room
  await page.setViewportSize({ width: 1280, height: 900 });
  await expect(part.getByRole("table", { name: "TEST papers" })).toBeVisible();
  await expect(cards).toHaveCount(0);
  await expect(
    part.getByRole("checkbox", { name: "TEST-Paper-4.pdf auswählen" }),
  ).toBeChecked();
});

for (const { name, width } of WIDTHS) {
  for (const theme of ["light", "dark"]) {
    for (const lang of ["en", "de"]) {
      test(`axe finds nothing: ${name} ${theme} ${lang}`, async ({ page }) => {
        const part = await open(page, width, theme, lang);
        await expect(part).toBeVisible();
        const { passes, violations } = await new AxeBuilder({ page })
          .withTags(["wcag2a", "wcag2aa", "wcag21a", "wcag21aa"])
          .analyze();
        expect(passes.map(({ id }) => id)).toContain("color-contrast");
        expect(
          violations.map(({ id, nodes }) => [
            id,
            ...nodes.map(({ target }) => String(target)),
          ]),
        ).toEqual([]);
      });
    }
  }
}
