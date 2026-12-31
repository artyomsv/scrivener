import path from "node:path";
import type { Page } from "@playwright/test";
import { accessibilityFaults } from "../../fixtures/accessibility.ts";
import {
  codeField,
  expect,
  LOGIN_WORDS,
  type LoginLanguage,
  openLogin,
  passwordField,
  sendPassword,
  setUpSecondFactor,
  test,
} from "../../fixtures/login.ts";
import { takePicture } from "../../fixtures/picture.ts";

// The login pages in our look (part 09, section 11.3), with the real Keycloak. T-A11-01, T-A11-03 and
// T-A11-05 look at each of them. The pictures are for a person who compares them with the app.

const PICTURES = path.join(import.meta.dirname, "../../test-results/pictures");

const TITLES = {
  en: { login: "Log in", setUp: "Set up the one-time code" },
  de: { login: "Anmelden", setUp: "Einmalcode einrichten" },
};
const BY_HAND = {
  en: "I cannot scan the picture",
  de: "Ich kann das Bild nicht scannen",
};

/** Light and dark on a desk, light on the smallest phone. A picture never shows the key of a user. */
async function takePictures(page: Page, name: string): Promise<void> {
  for (const [look, colorScheme, width] of [
    ["light", "light", 1280],
    ["dark", "dark", 1280],
    ["phone", "light", 320],
  ] as const) {
    await page.setViewportSize({ width, height: 800 });
    await page.emulateMedia({ colorScheme, reducedMotion: "reduce" });
    await page.evaluate(() => document.fonts.ready.then(() => null));
    await takePicture(page, {
      path: path.join(PICTURES, `${name}-${look}.png`),
      fullPage: true,
      scale: "css",
      mask: [
        page.getByRole("img"),
        page.getByRole("paragraph").filter({ hasText: /^[A-Z2-7 ]{16,}$/ }),
      ],
    });
  }
}

/**
 * The white space around the code of the picture, in parts of the code. A scanner needs 4. The mark in
 * the top left corner is 7 parts wide.
 */
function whiteAround(page: Page): Promise<number> {
  return page.getByRole("img").evaluate(async (element: HTMLImageElement) => {
    await element.decode();
    const { naturalWidth: width, naturalHeight: height } = element;
    const canvas = document.createElement("canvas");
    canvas.width = width;
    canvas.height = height;
    const context = canvas.getContext("2d");
    if (context === null) throw new Error("No canvas");
    context.drawImage(element, 0, 0);
    const { data } = context.getImageData(0, 0, width, height);
    const isDark = (x: number, y: number) =>
      (data[(y * width + x) * 4] ?? 255) < 128;
    let [left, top, right, bottom] = [width, height, 0, 0];
    for (let y = 0; y < height; y += 1) {
      for (let x = 0; x < width; x += 1) {
        if (!isDark(x, y)) continue;
        left = Math.min(left, x);
        top = Math.min(top, y);
        right = Math.max(right, x);
        bottom = Math.max(bottom, y);
      }
    }
    let end = left;
    while (end < width && isDark(end, top)) end += 1;
    const part = (end - left) / 7;
    if (part < 1) throw new Error("The picture has no code");
    const white = Math.min(left, top, width - 1 - right, height - 1 - bottom);
    return white / part;
  });
}

async function expectOurPage(page: Page, title: string): Promise<void> {
  await expect(page.getByRole("heading", { level: 1 })).toHaveText(title);
  // The name of the app comes from its settings.
  const name = (await page.title()).split(" - ")[1] ?? "";
  expect(name).not.toBe("");
  await expect(page.getByRole("banner")).toHaveText(name);
  const words = await page.evaluate(() => document.body.innerText);
  // The log of a red "toMatch" would show the key of the user.
  expect(/docvault|keycloak/i.test(words)).toBe(false);
  expect(await accessibilityFaults(page)).toEqual([]);
}

const TAGS = { tag: ["@pr", "@NFR-65"] };

for (const language of ["en", "de"] as const satisfies LoginLanguage[]) {
  const words = LOGIN_WORDS[language];

  test(`the form of the password: ${language}`, TAGS, async ({ page }) => {
    await openLogin(page, language);
    await page.getByRole("button", { name: words.logIn, exact: true }).click();
    await expect(
      page.getByRole("textbox", { name: words.user, exact: true }),
    ).toHaveAttribute("aria-invalid", "true");
    await expect(passwordField(page, language)).toBeEditable();
    await expectOurPage(page, TITLES[language].login);
    await takePictures(page, `login-password-${language}`);
  });

  test(
    `the set-up of the second factor: ${language}`,
    TAGS,
    async ({ page, makeUser }) => {
      const user = await makeUser("is missing");
      await sendPassword(page, user, language);
      await expect(codeField(page, language)).toBeEditable();
      await expectOurPage(page, TITLES[language].setUp);
      // Keycloak gives the apps in an order that changes. The page sorts them.
      const apps = page.getByRole("list").getByRole("list");
      await expect(apps.getByRole("listitem")).toHaveText([
        "FreeOTP",
        "Google Authenticator",
        "Microsoft Authenticator",
      ]);
      expect(await whiteAround(page)).toBeGreaterThanOrEqual(4);
      for (const colorScheme of ["light", "dark"] as const) {
        await page.emulateMedia({ colorScheme });
        await expect(page.getByRole("img")).toHaveCSS(
          "background-color",
          "rgb(255, 255, 255)",
        );
      }
      await takePictures(page, `login-set-up-${language}`);
    },
  );

  test(
    `the set-up with a typed key: ${language}`,
    TAGS,
    async ({ page, makeUser }) => {
      const user = await makeUser("is missing");
      await sendPassword(page, user, language);
      await page.getByRole("link", { name: BY_HAND[language] }).click();
      await expect(page.getByRole("img")).toHaveCount(0);
      await expectOurPage(page, TITLES[language].setUp);
      await takePictures(page, `login-set-up-key-${language}`);
    },
  );

  test(
    `the form of the one-time code: ${language}`,
    TAGS,
    async ({ page, makeUser }) => {
      const user = await makeUser("is set up");
      await sendPassword(page, user, language);
      await expect(codeField(page, language)).toBeEditable();
      await expectOurPage(page, TITLES[language].login);
      // Each user has a new name. With a fixed one the pictures of two runs are equal.
      await page
        .getByRole("textbox", { name: words.user, exact: true })
        .evaluate((field: HTMLInputElement) => {
          field.value = "TEST-user";
        });
      await takePictures(page, `login-code-${language}`);
    },
  );
}

test(
  "a wrong code in the set-up says so at its field, and the right one goes on",
  TAGS,
  async ({ page, makeUser }) => {
    const user = await makeUser("is missing");
    await sendPassword(page, user);
    await codeField(page).fill("000");
    await page
      .getByRole("button", { name: LOGIN_WORDS.en.next, exact: true })
      .click();
    await expect(codeField(page)).toHaveAttribute("aria-invalid", "true");
    await setUpSecondFactor(page, user);
    await expect.poll(() => new URL(page.url()).pathname).toBe("/");
  },
);
