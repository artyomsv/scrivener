import { axeFaults } from "../../fixtures/axe.ts";
import { expect, test } from "../../fixtures/listeners.ts";

// See startPageAxe.spec.ts.
test.use({ trace: "off" });

const TAGS = { tag: ["@pr", "@NFR-65"] };

for (const theme of ["light", "dark"] as const) {
  for (const locale of ["en-GB", "de-CH"]) {
    test.describe(() => {
      test.use({
        locale,
        colorScheme: theme,
        viewport: { width: 320, height: 568 },
      });

      test(
        `the privacy page at 320 px: ${theme} ${locale}`,
        TAGS,
        async ({ page }) => {
          const calls: string[] = [];
          page.on("request", (request) => {
            if (request.url().includes("/api/")) calls.push(request.url());
          });
          await page.goto("/privacy");
          const isGerman = locale === "de-CH";
          await expect(page.getByRole("heading", { level: 1 })).toHaveText(
            isGerman ? "Datenschutz" : "Privacy",
          );
          await expect(page.getByRole("main")).toContainText(
            isGerman ? "Dieser Text ist ein Entwurf." : "This text is a draft.",
          );
          const tooWide = await page.evaluate(() => {
            const { scrollWidth, clientWidth } = document.documentElement;
            return scrollWidth - clientWidth;
          });
          expect(tooWide).toBe(0);
          expect(await axeFaults(page)).toEqual([]);
          // It opens without a login and asks the service nothing.
          expect(calls).toEqual([]);
        },
      );
    });
  }
}
