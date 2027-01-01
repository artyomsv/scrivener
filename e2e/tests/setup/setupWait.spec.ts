import path from "node:path";
import { pageFaults } from "../../fixtures/accessibility.ts";
import { expect, test } from "../../fixtures/listeners.ts";
import { takePicture } from "../../fixtures/picture.ts";
import { showWholePage } from "../../fixtures/reference.ts";
import { openVault, turnOnSetup, VaultPaths } from "./setup.ts";

const PICTURES = path.join(import.meta.dirname, "../../test-results/pictures");

// See startPageAxe.spec.ts.
test.use({ trace: "off" });

const TOO_MANY = { code: "too_many_requests", status: 429, retryAfter: 240 };
const WORDS = {
  en: {
    title: "Continue with your set-up",
    field: "Vault code",
    unlock: "Unlock",
    wait: "Possible again in 4 minutes.",
  },
  de: {
    title: "Richten Sie Ihren Tresor weiter ein",
    field: "Tresorcode",
    unlock: "Entsperren",
    wait: "In 4 Minuten wieder möglich.",
  },
};

for (const language of ["en", "de"] as const) {
  test.describe(() => {
    test.use({ locale: language === "en" ? "en-GB" : "de-CH" });
    const { title, field, unlock, wait } = WORDS[language];

    test(
      `T-A11-01, T-A11-03 and T-A11-05 on the set-up after too many tries: ${language}`,
      { tag: ["@pr", "@NFR-65"] },
      async ({ page }) => {
        await page.clock.install();
        const paths = new VaultPaths();
        paths.save("ACTIVE");
        await paths.start(page);
        await turnOnSetup(page);
        await page.goto("/setup");
        paths.refuseOnce(TOO_MANY);
        await openVault(page);

        const code = page.getByLabel(field, { exact: true });
        const button = page.getByRole("button", { name: unlock, exact: true });
        await expect(page.getByRole("main")).toContainText(wait);
        await expect(
          page.getByRole("heading", { level: 2, name: title }),
        ).toBeFocused();
        await expect(code).toHaveCount(0);
        await expect(button).toBeDisabled();
        // The component library speaks a busy button in an element of its own for 7 seconds.
        await page.clock.runFor("10");
        expect(await pageFaults(page, "P02")).toEqual([]);
        for (const width of [390, 1280]) {
          await page.setViewportSize({ width, height: 844 });
          await showWholePage(page);
          await takePicture(page, {
            path: path.join(
              PICTURES,
              `p02-wait-${String(width)}-${language}.png`,
            ),
            scale: "css",
          });
        }

        await button.focus();
        await page.clock.runFor("04:00");
        await expect(code).toHaveValue("");
        await expect(code).toBeFocused();
        await openVault(page);
        await expect(
          page.getByRole("heading", { level: 2, name: title }),
        ).toHaveCount(0);
      },
    );
  });
}
