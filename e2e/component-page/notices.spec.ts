import { AxeBuilder } from "@axe-core/playwright";
import type { Page } from "@playwright/test";
import { expect, test } from "../fixtures/listeners.ts";
import {
  open,
  openMock,
  PICTURES,
  pictureOfPart,
  saveComparison,
  VIEWS,
} from "./pages.ts";

// Notices, loading states, menus and tabs (part 08, sections 6.3, 6.4 and 19).

const MENU = "Actions for TEST.pdf";
const WCAG = ["wcag2a", "wcag2aa", "wcag21a", "wcag21aa"];

const PARTS = [
  [
    "notices",
    "Notices, empty, loading, error",
    "Notices, empty, loading, error",
  ],
  ["bars", "Progress and cost", "Progress, cost, steps"],
  [
    "switches",
    "Tabs, menu, disclosure, tooltip",
    "Tabs, table, pager, menu, disclosure",
  ],
] as const;

async function pressTab(page: Page, times: number) {
  for (let press = 0; press < times; press++) await page.keyboard.press("Tab");
}

/** What a person does to see each part that lies over the page. */
const LAYERS = {
  menu: {
    built: (page: Page) => page.getByRole("button", { name: MENU }).click(),
    mock: (page: Page) =>
      page
        .getByRole("button", { name: /^Actions for/ })
        .first()
        .click(),
  },
  tooltip: {
    built: async (page: Page) => {
      await page.getByRole("button", { name: "Reserved" }).hover();
      await expect(page.getByRole("tooltip")).toBeVisible();
    },
    mock: async (page: Page) => {
      await page.getByRole("link", { name: "Fill guide", exact: true }).focus();
      await pressTab(page, 2);
    },
  },
  toast: {
    built: (page: Page) =>
      page.getByRole("button", { name: "Show a toast" }).click(),
    mock: (page: Page) =>
      page.getByRole("button", { name: "Show a toast" }).click(),
  },
} as const;

for (const { name, theme, width, height } of VIEWS) {
  for (const [id, title, mockTitle] of PARTS) {
    test(`T-REF-01 ${id} beside the mock-up: ${name}`, async ({ page }) => {
      await page.setViewportSize({ width, height });
      await open(page, theme, "en");
      const built = await pictureOfPart(page, title);
      await openMock(page, theme);
      const mock = await pictureOfPart(page, mockTitle);
      await saveComparison(page, `compare-${id}-${name}`, [mock, built]);
    });
  }

  for (const [id, { built, mock }] of Object.entries(LAYERS)) {
    test(`T-REF-01 open ${id} beside the mock-up: ${name}`, async ({
      page,
    }) => {
      await page.setViewportSize({ width, height });
      await open(page, theme, "en");
      await built(page);
      const right = await page.screenshot();
      await openMock(page, theme);
      await mock(page);
      const left = await page.screenshot();
      await saveComparison(page, `compare-${id}-${name}`, [left, right]);
    });
  }
}

/** The names of the broken rules and the places. */
async function faults(page: Page): Promise<string[]> {
  const { violations } = await new AxeBuilder({ page })
    .withTags(WCAG)
    .analyze();
  return violations.flatMap(({ id, nodes }) =>
    nodes.map(({ target }) => `${id}: ${target.join(" ")}`),
  );
}

for (const theme of ["light", "dark"] as const) {
  for (const language of ["en", "de"] as const) {
    test(
      `T-A11-08 axe finds no fault: ${theme} ${language}`,
      { tag: "@NFR-65" },
      async ({ page }) => {
        await open(page, theme, language);
        expect(await faults(page)).toEqual([]);

        await page.getByRole("button", { name: "Show a toast" }).click();
        await expect(
          page.getByRole("region", { name: /^(Messages|Meldungen)$/ }),
        ).toBeVisible();
        await page.getByRole("button", { name: MENU }).focus();
        await page.keyboard.press("Enter");
        await expect(page.getByRole("menu")).toBeVisible();
        expect(await faults(page)).toEqual([]);

        await page.keyboard.press("Escape");
        await expect(page.getByRole("tooltip")).toBeVisible();
        expect(await faults(page)).toEqual([]);
      },
    );
  }
}

test(
  "T-A11-08 axe finds a planted fault",
  { tag: "@NFR-65" },
  async ({ page }) => {
    await open(page, "light", "en");
    await page.evaluate(() => {
      document.body.append(document.createElement("img"));
    });
    expect(await faults(page)).toEqual(["image-alt: img"]);
  },
);

test(
  "T-A11-08 loading is announced once, and there is one region of each kind",
  { tag: "@NFR-65" },
  async ({ page }) => {
    await open(page, "light", "en");
    // The first status is the line of this page that names the theme.
    await expect(page.getByRole("status")).toHaveCount(2);
    await expect(page.getByRole("alert")).toHaveCount(1);
    await expect(page.getByRole("status").last()).toHaveText("Loading");
  },
);

test(
  "T-A11-08 reduced motion stops all movement, and the text says what runs",
  { tag: "@NFR-65" },
  async ({ page }) => {
    const movements = () =>
      page.evaluate(() => document.getAnimations().length);
    await open(page, "light", "en");
    const part = page.getByRole("region", { name: "Notices, empty" });
    await expect(
      part.getByRole("heading", { name: "Reading TEST-Scan.jpg" }),
    ).toBeVisible();
    await expect(
      part.getByRole("paragraph").filter({ hasText: /^Loading$/ }),
    ).toBeVisible();
    expect(await movements()).toBe(0);
    // The planted fault: with motion the search finds some.
    await page.emulateMedia({ reducedMotion: "no-preference" });
    await expect.poll(movements).toBeGreaterThan(0);
  },
);

test("a menu works with the keyboard and gives the focus back", async ({
  page,
}) => {
  await open(page, "light", "en");
  const button = page.getByRole("button", { name: MENU });
  const menu = page.getByRole("menu", { name: MENU });
  const items = menu.getByRole("menuitem");
  await button.focus();
  await page.keyboard.press("Enter");
  await expect(items.nth(0)).toBeFocused();
  // The page behind the menu is hidden from a screen reader.
  await expect(
    page.getByRole("button", { name: MENU, includeHidden: true }),
  ).toHaveCSS("border-top-color", "rgb(0, 0, 0)");
  await page.keyboard.press("ArrowDown");
  await expect(items.nth(1)).toBeFocused();
  await expect(items.nth(1)).toHaveCSS("outline-width", "3px");
  await page.keyboard.press("End");
  await expect(items.nth(2)).toBeFocused();
  await page.keyboard.press("Escape");
  await expect(menu).toHaveCount(0);
  await expect(button).toBeFocused();

  await page.keyboard.press("ArrowDown");
  await expect(items.nth(0)).toBeFocused();
  // The focus stays in the menu until it closes.
  await page.keyboard.press("Tab");
  await expect(menu).toBeVisible();
  await page.keyboard.press("Escape");
  await expect(menu).toHaveCount(0);
  await expect(button).toBeFocused();
});

test("a click beside a menu only closes it", async ({ page }) => {
  await open(page, "light", "en");
  const other = page.getByRole("tab", { name: "Amounts" });
  await page.getByRole("button", { name: MENU }).click();
  await expect(page.getByRole("menu")).toBeVisible();
  const box = await other.boundingBox();
  if (box === null) throw new Error("The tab has no place");
  await page.mouse.click(box.x + 5, box.y + 5);
  await expect(page.getByRole("menu")).toHaveCount(0);
  await expect(other).toHaveAttribute("aria-selected", "false");
  // The same click without the menu presses the tab.
  await page.mouse.click(box.x + 5, box.y + 5);
  await expect(other).toHaveAttribute("aria-selected", "true");
});

test.describe("with a finger", () => {
  test.use({ hasTouch: true });

  test("a menu opens, does its action and closes", async ({ page }) => {
    await open(page, "light", "en");
    await page.getByRole("button", { name: MENU }).tap();
    await page.getByRole("menuitem", { name: "Change details" }).tap();
    await expect(page.getByRole("menu")).toHaveCount(0);
    await expect(page.getByRole("region", { name: "Messages" })).toContainText(
      "TEST changed",
    );
    await page.getByRole("button", { name: MENU }).tap();
    await expect(page.getByRole("menu")).toBeVisible();
    await page.touchscreen.tap(5, 5);
    await expect(page.getByRole("menu")).toHaveCount(0);
  });
});

test("an icon button shows its name to the pointer and to the keyboard", async ({
  page,
}) => {
  await open(page, "light", "en");
  const button = page.getByRole("button", { name: MENU });
  const tooltip = page.getByRole("tooltip");
  await button.hover();
  await expect(tooltip).toHaveText(MENU);
  await page.mouse.move(0, 0);
  await expect(tooltip).toHaveCount(0);
  await page.getByRole("link", { name: "Fill guide" }).focus();
  // Over the two disclosures
  await pressTab(page, 3);
  await expect(button).toBeFocused();
  await expect(tooltip).toHaveText(MENU);
  await expect(button).toHaveAccessibleDescription("");
  await page.keyboard.press("Escape");
  await expect(tooltip).toHaveCount(0);
  await expect(button).toBeFocused();
});

test("tabs and disclosures work with the keyboard", async ({ page }) => {
  await open(page, "light", "en");
  const tabs = page.getByRole("tablist", { name: "Documents" });
  await tabs.getByRole("tab", { name: "All 28" }).focus();
  await page.keyboard.press("ArrowRight");
  await expect(tabs.getByRole("tab", { name: "Amounts" })).toBeFocused();
  await expect(page.getByRole("tabpanel")).toHaveText("TEST amounts");
  await page.keyboard.press("Tab");
  await expect(page.getByRole("tabpanel")).toBeFocused();

  const inside = page
    .getByRole("paragraph")
    .filter({ hasText: "Text inside." });
  await page.getByRole("link", { name: "Fill guide" }).focus();
  await page.keyboard.press("Tab");
  await expect(inside).toBeHidden();
  await page.keyboard.press("Enter");
  await expect(inside).toBeVisible();
});

test("a toast gives the focus back to the button", async ({ page }) => {
  await open(page, "light", "en");
  const button = page.getByRole("button", { name: "Show a toast" });
  const messages = page.getByRole("region", { name: "Messages" });
  await button.focus();
  await page.keyboard.press("Enter");
  await expect(messages).toHaveText("Saved");
  await expect(page.getByRole("status").last()).toContainText("Saved");
  await messages.getByRole("button", { name: "Close" }).focus();
  await page.keyboard.press("Enter");
  await expect(messages).toHaveCount(0);
  await expect(button).toBeFocused();
});

test("an open menu fits on a page of 320 px", async ({ page }) => {
  await page.setViewportSize({ width: 320, height: 640 });
  await open(page, "light", "de");
  await page.getByRole("button", { name: "TEST actions" }).click();
  const box = await page.getByRole("menu").boundingBox();
  expect(box?.x).toBeGreaterThanOrEqual(0);
  expect((box?.x ?? 0) + (box?.width ?? 999)).toBeLessThanOrEqual(320);
  const width = await page.evaluate(() => document.documentElement.scrollWidth);
  expect(width).toBeLessThanOrEqual(320);
});

test("picture with the forced colours of the system", async ({ page }) => {
  await open(page, "light", "en");
  await page.emulateMedia({ forcedColors: "active" });
  await page.screenshot({
    path: `${PICTURES}/forced-colours.png`,
    fullPage: true,
  });
});
