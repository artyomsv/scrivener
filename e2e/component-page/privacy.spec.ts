import { axeFaults } from "../fixtures/axe.ts";
import { expect, test } from "../fixtures/listeners.ts";
import { openScreen, saveComparison, serveMock, VIEWS } from "./page.ts";

const WIDTHS = [
  ...VIEWS,
  { name: "small-light", theme: "light", width: 320, height: 568 },
] as const;

for (const { name, theme, width, height } of WIDTHS) {
  test(`T-REF-01 p31 beside the reference: ${name}`, async ({ page }) => {
    await page.setViewportSize({ width, height });
    await openScreen(page, "privacy", { theme });
    const built = await page.screenshot({ fullPage: true });
    await serveMock(page);
    await page.goto(`/mock/desk/index.html?app=1&theme=${theme}#p31`);
    await expect(page.getByRole("heading", { level: 1 })).toBeVisible();
    await page.evaluate(() => document.fonts.ready.then(() => null));
    const mock = await page.screenshot({ fullPage: true });
    await saveComparison(page, `compare-p31-${name}`, [mock, built]);
  });
}

for (const theme of ["light", "dark"] as const) {
  for (const language of ["en", "de"] as const) {
    test(
      `T-A11-08 axe finds no fault on the privacy page: ${theme} ${language}`,
      { tag: "@NFR-65" },
      async ({ page }) => {
        await openScreen(page, "privacy", { theme, language });
        expect(await axeFaults(page)).toEqual([]);
      },
    );
  }
}
