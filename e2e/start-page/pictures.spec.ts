import { expect, test } from "../fixtures/listeners.ts";

// The listeners of "test" make each of these tests red if there is a CSP report, a line in the
// console or a request to another origin.

// The sizes of design/reference/index.json
const VIEWS = [
  { name: "desktop-light", theme: "light", width: 1280, height: 900 },
  { name: "desktop-dark", theme: "dark", width: 1280, height: 900 },
  { name: "phone-light", theme: "light", width: 390, height: 844 },
] as const;

for (const { name, theme, width, height } of VIEWS) {
  for (const locale of ["en-GB", "de-CH"]) {
    const language = locale.slice(0, 2);
    test.describe(() => {
      test.use({ locale, viewport: { width, height }, colorScheme: theme });

      test(`the start page opens: ${name} ${language}`, async ({ page }) => {
        await page.goto("/");
        const heading = page.getByRole("heading", { level: 1 });
        await expect(heading).toHaveText(/./);
        // Without its text, the page would show the key.
        await expect(heading).not.toHaveText("app.name");
        await expect(page).toHaveTitle((await heading.textContent()) ?? "");
        const shown = await page.evaluate(() => document.documentElement.lang);
        expect(shown).toBe(language);
        await page.evaluate(() => document.fonts.ready.then(() => null));
        await page.screenshot({
          path: `start-page/test-results/pictures/${name}-${language}.png`,
        });
      });
    });
  }
}
