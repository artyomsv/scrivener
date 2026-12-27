import type { Page } from "@playwright/test";
import { expect, test } from "../../fixtures/listeners.ts";
import {
  makeFaults,
  openVault,
  press,
  useTestCode,
  VaultPaths,
} from "./setup.ts";

const MARGIN = { top: "15mm", right: "15mm", bottom: "15mm", left: "15mm" };
const NAMES = {
  en: ["Show my recovery key", "Recovery key"],
  de: [
    "Meinen Wiederherstellungsschlüssel anzeigen",
    "Wiederherstellungsschlüssel",
  ],
} as const;

/** Only in the memory of the test. The margin is the one of a usual printer. */
async function pages(page: Page, format: "A4" | "Letter"): Promise<number> {
  const file = await page.pdf({ format, margin: MARGIN });
  return file.toString("latin1").match(/\/Type\s*\/Page\b/g)?.length ?? 0;
}

for (const language of ["en", "de"] as const) {
  test.describe(() => {
    test.use({ locale: language === "en" ? "en-GB" : "de-CH" });

    test(
      `the recovery key needs one page on A4 and on US Letter: ${language}`,
      { tag: ["@pr", "@NFR-65"] },
      async ({ page, browserName }) => {
        const [button, name] = NAMES[language];
        const paths = new VaultPaths();
        paths.save("ACTIVE");
        await paths.start(page);
        await makeFaults(page);
        await useTestCode(page);
        await page.goto("/setup");
        await openVault(page);
        await press(page, button);
        const sheet = page.getByRole("region", { name, exact: true });
        await expect(sheet).toBeVisible();

        // Only Chromium makes a PDF.
        if (browserName !== "chromium") return;
        // Without this, the PDF can hold the page of the screen.
        await page.emulateMedia({ media: "print" });
        expect(await pages(page, "A4")).toBe(1);
        expect(await pages(page, "Letter")).toBe(1);

        // A sheet that is too long is found.
        await sheet.evaluate((part) => {
          part.style.height = "400mm";
        });
        expect(await pages(page, "A4")).toBeGreaterThan(1);
      },
    );
  });
}
