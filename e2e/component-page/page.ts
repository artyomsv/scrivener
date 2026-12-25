import path from "node:path";
import type { Locator, Page } from "@playwright/test";
import { expect } from "../fixtures/listeners.ts";

// What the tests of the component page share. Each group of components has its own spec file.

/** The internal page with all components. ci/component-page.sh puts it in the place of the start page. */
export const PAGE = "/";
export const PICTURES = "component-page/test-results/pictures";

// The sizes of design/reference/index.json
export const VIEWS = [
  { name: "desktop-light", theme: "light", width: 1280, height: 900 },
  { name: "desktop-dark", theme: "dark", width: 1280, height: 900 },
  { name: "phone-light", theme: "light", width: 390, height: 844 },
] as const;

/** The line of the page that names the theme and the language. Another status is a live region. */
export function shownChoice(page: Page): Locator {
  return page.getByRole("main").getByRole("status");
}

/** The choice is there before the page starts. Two clicks on this large page need more time than its start. */
async function choose(page: Page, theme: string, language: string) {
  await page.addInitScript(
    ([chosenTheme, chosenLanguage]) => {
      if (location.protocol !== "https:") return; // about:blank has no storage
      localStorage.setItem("docvault.theme", chosenTheme);
      localStorage.setItem("docvault.lang", chosenLanguage);
    },
    [theme, language] as const,
  );
}

/** Clicks on the buttons of the page for the theme and the language. */
export async function clickChoice(page: Page, theme: string, language: string) {
  await page.getByRole("button", { name: `Theme ${theme}` }).click();
  await page.getByRole("button", { name: `Language ${language}` }).click();
}

export async function open(page: Page, theme: string, language: string) {
  // Without motion, as in design/reference. Else a picture can show half a change of a colour.
  await page.emulateMedia({ reducedMotion: "reduce" });
  await choose(page, theme, language);
  await page.goto(PAGE);
  await expect(shownChoice(page)).toHaveText(
    `Theme: ${theme}. Language: ${language}.`,
  );
  // The loading shapes come after 200 ms. Else a picture or axe can miss them.
  await expect(
    page.getByRole("heading", { name: "Reading TEST-Scan.jpg" }),
  ).toBeVisible();
  // A component under the pointer would be in its state "hovered".
  await page.mouse.move(0, 0);
  await page.evaluate(() => document.fonts.ready.then(() => null));
}

/**
 * The section of a heading, over the full width of the window. So both sides have one scale. With a
 * name, the picture is also kept as a file.
 */
export async function pictureOfPart(page: Page, title: string, name?: string) {
  const heading = page.getByRole("heading", { name: title, exact: true });
  const { y, height } = await heading.evaluate((element) => {
    let part: Element | null = element;
    while (part !== null && part.localName !== "section") {
      part = part.parentElement;
    }
    if (part === null) throw new Error("The heading stands in no section");
    const box = part.getBoundingClientRect();
    return { y: box.y + window.scrollY, height: box.height };
  });
  return page.screenshot({
    clip: { x: 0, y, width: page.viewportSize()?.width ?? 0, height },
    fullPage: true,
    ...(name === undefined ? {} : { path: `${PICTURES}/${name}.png` }),
  });
}

/**
 * The files of the mock-up come from a folder that ci/component-page.sh makes, and not from the
 * server: its policy blocks the inline styles of the mock-up. All other answers stay as they are.
 */
export async function serveMock(page: Page) {
  await page.route("**/mock/**", (route) =>
    route.fulfill({
      path: path.join(
        import.meta.dirname,
        new URL(route.request().url()).pathname,
      ),
    }),
  );
}

/** The mock-up with the font of the app. */
export async function openMock(page: Page, theme: string) {
  await serveMock(page);
  await page.goto("/mock/demo.html");
  await page.evaluate((value) => {
    document.documentElement.setAttribute("data-theme", value);
  }, theme);
  await page.evaluate(() => document.fonts.ready.then(() => null));
}

/** T-REF-01: the mock-up on the left, the built component on the right. */
export async function saveComparison(
  page: Page,
  name: string,
  pictures: Buffer[],
) {
  const width = page.viewportSize()?.width ?? 0;
  await page.goto("about:blank");
  await page.setViewportSize({ width: 2 * width, height: 100 });
  const images = pictures.map(
    (picture) =>
      `<img alt="" width="50%" src="data:image/png;base64,${picture.toString("base64")}">`,
  );
  await page.setContent(
    `<body style="margin:0;display:flex;align-items:start">${images.join("")}`,
  );
  await page.screenshot({ path: `${PICTURES}/${name}.png`, fullPage: true });
}

/** T-REF-01 for one part of the page: its title, and the title of the same part of the mock-up. */
export async function compareWithMock(
  page: Page,
  theme: string,
  picture: string,
  titles: { built: string; mock: string },
) {
  await open(page, theme, "en");
  const built = await pictureOfPart(page, titles.built);
  await openMock(page, theme);
  const mock = await pictureOfPart(page, titles.mock);
  await saveComparison(page, picture, [mock, built]);
}

/** An error screen or a shell takes the whole window, so its name is in the address. */
export async function openScreen(
  page: Page,
  id: string,
  { theme = "light", language = "en" } = {},
) {
  await page.emulateMedia({ reducedMotion: "reduce" });
  await choose(page, theme, language);
  await page.goto(`${PAGE}#${id}`);
  await expect(page.getByRole("heading", { level: 1 })).toBeVisible();
  await page.evaluate(() => document.fonts.ready.then(() => null));
}
