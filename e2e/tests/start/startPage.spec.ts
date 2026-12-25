import { expect, test } from "../../fixtures/listeners.ts";
import { SENTENCE } from "./welcome.ts";

// The listeners of "test" make each of these tests red if there is a CSP report, a line in the
// console or a request to another origin.

const TAGS = { tag: ["@pr", "@NFR-64", "@NFR-65"] };

// The sizes of design/reference/index.json
const VIEWS = [
  { name: "desktop-light", theme: "light", width: 1280, height: 900 },
  { name: "desktop-dark", theme: "dark", width: 1280, height: 900 },
  { name: "phone-light", theme: "light", width: 390, height: 844 },
] as const;

// Nobody is logged in, so the home page leads to the welcome page.
const TITLE = { en: "Welcome", de: "Willkommen" };

const LOCALES = [
  ["en-GB", "en"],
  ["de-CH", "de"],
] as const;

const GROUND = { light: "rgb(212, 237, 247)", dark: "rgb(7, 33, 49)" };

for (const { name, theme, width, height } of VIEWS) {
  for (const [locale, language] of LOCALES) {
    test.describe(() => {
      test.use({ locale, viewport: { width, height }, colorScheme: theme });

      test(
        `the start page opens: ${name} ${language}`,
        TAGS,
        async ({ page }) => {
          await page.goto("/");
          const heading = page.getByRole("heading", { level: 1 });
          await expect(heading).toHaveText(SENTENCE[language]);
          await expect(page).toHaveTitle(
            new RegExp(`^${TITLE[language]} - \\S+$`),
          );
          // Without its text, the title would have the key.
          await expect(page).not.toHaveTitle(/app\.name/);
          await expect(page).toHaveURL(/\/welcome$/);
          const shown = await page.evaluate(
            () => document.documentElement.lang,
          );
          expect(shown).toBe(language);
        },
      );
    });
  }
}

// ci/test-web.sh compares each value with the specification. Here the service stands behind "web",
// and a header that both send would have its value twice.
test("the page and the API have the headers", TAGS, async ({ page }) => {
  const answer = await page.goto("/");
  const api = await page.evaluate(async () => {
    const { status, headers } = await fetch("/api/public-config");
    return { status, headers: Object.fromEntries(headers) };
  });
  const both = {
    "cache-control": "no-store",
    "cross-origin-opener-policy": "same-origin",
    "cross-origin-resource-policy": "same-origin",
    "referrer-policy": "no-referrer",
    "x-content-type-options": "nosniff",
  };
  expect(answer?.headers()).toMatchObject({
    ...both,
    "content-security-policy": expect.stringMatching(
      /^default-src 'none'; script-src 'self'; style-src 'self'; .*; require-trusted-types-for 'script'$/,
    ),
  });
  expect(api.status).toBe(200);
  expect(api.headers).toMatchObject({
    ...both,
    "content-security-policy":
      "default-src 'none'; frame-ancestors 'none'; sandbox",
  });
});

for (const theme of ["light", "dark"] as const) {
  test(
    `the chosen theme ${theme} is there before the app starts`,
    TAGS,
    async ({ page }) => {
      await page.emulateMedia({
        colorScheme: theme === "light" ? "dark" : "light",
      });
      await page.addInitScript((value) => {
        localStorage.setItem("docvault.theme", value);
        localStorage.setItem("docvault.lang", "en");
      }, theme);
      // The scripts of the app wait, so only theme.js can set the theme.
      const app = Promise.withResolvers<undefined>();
      await page.route("**/assets/*.js", async (route) => {
        await app.promise;
        await route.continue();
      });
      await page.goto("/", { waitUntil: "commit" });
      await expect
        .poll(() =>
          page.evaluate(() =>
            document.readyState === "loading"
              ? "loading"
              : getComputedStyle(document.body).backgroundColor,
          ),
        )
        .toBe(GROUND[theme]);
      expect(await page.evaluate(() => document.documentElement.lang)).toBe(
        "en",
      );
      await expect(page.getByRole("heading")).toHaveCount(0);

      app.resolve(undefined);
      await expect(page.getByRole("heading", { level: 1 })).toBeVisible();
    },
  );
}

test(
  "without a choice the theme follows the system",
  TAGS,
  async ({ page }) => {
    await page.goto("/");
    await expect(page.getByRole("heading", { level: 1 })).toBeVisible();
    const ground = () =>
      page.evaluate(() => getComputedStyle(document.body).backgroundColor);
    await page.emulateMedia({ colorScheme: "dark" });
    expect(await ground()).toBe(GROUND.dark);
    await page.emulateMedia({ colorScheme: "light" });
    expect(await ground()).toBe(GROUND.light);
  },
);

test("the page shows its own font", TAGS, async ({ page }) => {
  await page.goto("/");
  await expect(page.getByRole("heading", { level: 1 })).toBeVisible();
  const loaded = await page.evaluate(async () => {
    const fonts = await document.fonts.ready;
    return [...fonts]
      .filter((font) => font.status === "loaded")
      .map((font) => font.family.replaceAll('"', ""));
  });
  expect(loaded).toEqual(["Archivo"]);
});
