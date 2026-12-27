import type { Page } from "@playwright/test";
import { axeFaults } from "../fixtures/axe.ts";
import {
  COLUMN_WIDTHS,
  TEXT_SIZES,
  wordsOutside,
} from "../fixtures/columnWords.ts";
import { expect, test } from "../fixtures/listeners.ts";
import { openScreen, saveComparison, serveMock, VIEWS } from "./page.ts";

// The shell around a page (part 08, section 6.2). The app cannot open a vault yet, so its states are here.

const NFR = { tag: "@NFR-65" };
const SHELLS = [
  "shell-open",
  "shell-soon",
  "shell-locked",
  "shell-setup",
] as const;

/** Each shell beside a page of the mock-up that has the same one. */
const COMPARED = [
  ["shell-open", "p32"],
  ["shell-locked", "p21-waiting"],
] as const;

const WIDTHS = [
  ...VIEWS,
  { name: "tablet-light", theme: "light", width: 768, height: 1024 },
  { name: "small-light", theme: "light", width: 320, height: 568 },
] as const;

for (const { name, theme, width, height } of WIDTHS) {
  for (const [id, mockId] of COMPARED) {
    test(`T-REF-01 ${id} beside the reference: ${name}`, async ({ page }) => {
      await page.setViewportSize({ width, height });
      await openScreen(page, id, { theme });
      const built = await page.screenshot();
      await serveMock(page);
      await page.goto(`/mock/desk/index.html?app=1&theme=${theme}#${mockId}`);
      await expect(page.getByRole("heading", { level: 1 })).toBeVisible();
      await page.evaluate(() => document.fonts.ready.then(() => null));
      const mock = await page.screenshot();
      await saveComparison(page, `compare-${id}-${name}`, [mock, built]);
    });
  }
}

for (const width of [320, 768, 1280]) {
  for (const theme of ["light", "dark"] as const) {
    for (const language of ["en", "de"] as const) {
      test(
        `T-A11-08 axe finds no fault in the shell: ${String(width)} ${theme} ${language}`,
        NFR,
        async ({ page }) => {
          await page.setViewportSize({ width, height: 800 });
          for (const id of SHELLS) {
            await openScreen(page, id, { theme, language });
            expect(await axeFaults(page)).toEqual([]);
          }
        },
      );
    }
  }
}

/** The page, and each link and button with words that are wider than their place. */
async function tooWide(page: Page): Promise<string[]> {
  const isTooWide = await page.evaluate(() => {
    const { scrollWidth, clientWidth } = document.documentElement;
    return scrollWidth > clientWidth;
  });
  const controls = page.getByRole("link").or(page.getByRole("button"));
  const cut = await controls.evaluateAll((elements) =>
    elements
      .filter((element) => element.scrollWidth > element.clientWidth + 1)
      .map((element) => element.textContent),
  );
  return [...(isTooWide ? ["the page"] : []), ...cut];
}

for (const width of [320, 390, 640, 768, 1024]) {
  test(
    `the shell needs no scrolling to the side: ${String(width)} px`,
    NFR,
    async ({ page }) => {
      await page.setViewportSize({ width, height: 568 });
      for (const id of SHELLS) {
        for (const language of ["de", "en"]) {
          await openScreen(page, id, { language });
          expect(await tooWide(page)).toEqual([]);
        }
      }
    },
  );
}

for (const language of ["en", "de"]) {
  test(
    `the left column of the shell holds its words: ${language}`,
    NFR,
    async ({ page }) => {
      const found: Record<string, string[]> = {};
      for (const id of ["shell-open", "shell-soon", "shell-locked"]) {
        await openScreen(page, id, { language });
        // A phone has no left column.
        for (const width of COLUMN_WIDTHS.filter((each) => each >= 640)) {
          await page.setViewportSize({ width, height: 800 });
          for (const size of TEXT_SIZES) {
            const words = await wordsOutside(
              page.getByRole("navigation"),
              size,
            );
            if (words.length > 0) {
              found[`${id}, ${String(width)} px, ${String(size)} %`] = words;
            }
          }
        }
      }
      expect(found).toEqual({});
    },
  );
}

test("one navigation is visible at each width", NFR, async ({ page }) => {
  await openScreen(page, "shell-open");
  const navigation = page.getByRole("navigation", { name: "Main" });
  for (const [width, links] of [
    [320, 4],
    [640, 10],
    [1280, 10],
  ] as const) {
    await page.setViewportSize({ width, height: 800 });
    await expect(navigation).toHaveCount(1);
    await expect(navigation.getByRole("link")).toHaveCount(links);
  }
});

test(
  "the keyboard goes over the navigation to the page",
  NFR,
  async ({ page }) => {
    await page.setViewportSize({ width: 1280, height: 900 });
    await openScreen(page, "shell-open");
    const skip = page.getByRole("link", { name: "Skip to content" });
    await expect(skip).not.toBeInViewport();
    // The heading of the sample has the focus. Before it come the whole navigation and the skip link.
    await page.getByRole("link", { name: /, home$/ }).focus();
    await page.keyboard.press("Shift+Tab");
    await expect(skip).toBeFocused();
    await expect(skip).toBeInViewport();
    await page.keyboard.press("Enter");
    await expect(page.getByRole("main")).toBeFocused();
    expect(new URL(page.url()).hash).toBe("#shell-open");
    await page.keyboard.press("Tab");
    await expect(
      page.getByRole("main").getByRole("link", { name: "Home" }),
    ).toBeFocused();
  },
);

test(
  "the menu More of a phone opens inside the window",
  NFR,
  async ({ page }) => {
    await page.setViewportSize({ width: 320, height: 568 });
    await openScreen(page, "shell-open");
    const more = page.getByRole("button", { name: "More" });
    await more.focus();
    await page.keyboard.press("Enter");
    const menu = page.getByRole("menu");
    await expect(menu.getByRole("menuitem")).toHaveText([
      "Search",
      "Questions",
      "Sources",
      "Activity",
      "Settings",
      "Admin",
      "Log out",
    ]);
    const box = await menu.boundingBox();
    expect(box?.x).toBeGreaterThanOrEqual(0);
    expect((box?.x ?? 0) + (box?.width ?? 999)).toBeLessThanOrEqual(320);
    await page.keyboard.press("Escape");
    await expect(menu).toHaveCount(0);
    await expect(more).toBeFocused();
  },
);
