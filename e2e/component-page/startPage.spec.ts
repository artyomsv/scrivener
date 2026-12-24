import { expect, test } from "../fixtures/listeners.ts";

// The listeners of "test" make each of these tests red if there is a CSP report, a line in the
// console or a request to another origin.

const GROUND = { light: "rgb(212, 237, 247)", dark: "rgb(7, 33, 49)" };

for (const theme of ["light", "dark"] as const) {
  test(`the chosen theme ${theme} is there before the app starts`, async ({
    page,
  }) => {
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
    expect(await page.evaluate(() => document.documentElement.lang)).toBe("en");
    await expect(page.getByRole("heading")).toHaveCount(0);

    app.resolve(undefined);
    await expect(page.getByRole("heading")).toBeVisible();
  });
}

test("without a choice the theme follows the system", async ({ page }) => {
  await page.goto("/");
  await expect(page.getByRole("heading")).toBeVisible();
  const ground = () =>
    page.evaluate(() => getComputedStyle(document.body).backgroundColor);
  await page.emulateMedia({ colorScheme: "dark" });
  expect(await ground()).toBe(GROUND.dark);
  await page.emulateMedia({ colorScheme: "light" });
  expect(await ground()).toBe(GROUND.light);
});

test("the page shows its own font", async ({ page }) => {
  await page.goto("/");
  await expect(page.getByRole("heading")).toBeVisible();
  const loaded = await page.evaluate(async () => {
    const fonts = await document.fonts.ready;
    return [...fonts]
      .filter((font) => font.status === "loaded")
      .map((font) => font.family.replaceAll('"', ""));
  });
  expect(loaded).toEqual(["Archivo"]);
});
