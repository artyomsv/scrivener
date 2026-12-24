import type { Page } from "@playwright/test";
import { expect, test } from "../fixtures/listeners.ts";

const PAGE = "/component-page/components.html";
const PICTURES = "component-page/test-results/pictures";

// The sizes of design/reference/index.json
const VIEWS = [
  { name: "desktop-light", theme: "light", width: 1280, height: 900 },
  { name: "desktop-dark", theme: "dark", width: 1280, height: 900 },
  { name: "phone-light", theme: "light", width: 390, height: 844 },
] as const;

async function open(page: Page, theme: string, language: string) {
  await page.goto(PAGE);
  await page.getByRole("button", { name: `Theme ${theme}` }).click();
  await page.getByRole("button", { name: `Language ${language}` }).click();
  await expect(page.getByRole("status")).toHaveText(
    `Theme: ${theme}. Language: ${language}.`,
  );
  // The pointer would leave the last button in its state "hovered".
  await page.mouse.move(0, 0);
  await page.evaluate(() => document.fonts.ready.then(() => null));
}

/** One part of the mock-up with the font of the app. */
async function pictureOfMock(page: Page, theme: string, title: string) {
  await page.goto("/mock/demo.html");
  await page.evaluate((value) => {
    document.documentElement.setAttribute("data-theme", value);
  }, theme);
  await page.evaluate(() => document.fonts.ready.then(() => null));
  const heading = page.getByRole("heading", { name: title });
  const area = await heading.evaluate((element) => {
    // The heading stands in a frame, and the frame in the section.
    const box = element.parentElement?.parentElement?.getBoundingClientRect();
    if (box === undefined) throw new Error("The mock-up has another form");
    const { x, y, width, height } = box;
    return { x, y: y + window.scrollY, width, height };
  });
  return page.screenshot({ clip: area, fullPage: true });
}

/** T-REF-01: the mock-up on the left, the built component on the right. */
async function saveComparison(page: Page, name: string, pictures: Buffer[]) {
  const { width, height } = page.viewportSize() ?? { width: 0, height: 0 };
  await page.goto("about:blank");
  await page.setViewportSize({ width: 2 * width, height });
  const images = pictures.map(
    (picture) =>
      `<img alt="" width="50%" src="data:image/png;base64,${picture.toString("base64")}">`,
  );
  await page.setContent(
    `<body style="margin:0;display:flex;align-items:start">${images.join("")}`,
  );
  await page.screenshot({ path: `${PICTURES}/${name}.png`, fullPage: true });
}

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
  ] as const) {
    test(`T-REF-01 ${title} beside the mock-up: ${name}`, async ({ page }) => {
      await page.setViewportSize({ width, height });
      await open(page, theme, "en");
      const built = await page
        .getByRole("region", { name: title })
        .screenshot();
      const mock = await pictureOfMock(page, theme, mockTitle);
      await saveComparison(page, `compare-${id}-${name}`, [mock, built]);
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
});

test("the page keeps only its fixed names in the browser", async ({ page }) => {
  await open(page, "dark", "de");
  await page.reload();
  await expect(page.getByRole("status")).toHaveText(
    "Theme: dark. Language: de.",
  );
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
