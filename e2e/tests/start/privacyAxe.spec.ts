import { pageFaults } from "../../fixtures/accessibility.ts";
import { expect, test } from "../../fixtures/listeners.ts";

// See startPageAxe.spec.ts.
test.use({ trace: "off" });

const TAGS = { tag: ["@pr", "@NFR-65"] };

for (const locale of ["en-GB", "de-CH"]) {
  test.describe(() => {
    test.use({ locale });

    test(
      `T-A11-01, T-A11-03 and T-A11-05 on the privacy page: ${locale}`,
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
        expect(await pageFaults(page, "P31")).toEqual([]);
        // It opens without a login and asks the service nothing.
        expect(calls).toEqual([]);
      },
    );
  });
}
