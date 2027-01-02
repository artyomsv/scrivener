import { pageFaults } from "../../fixtures/accessibility.ts";
import { expect, expectRefusal, test } from "../../fixtures/listeners.ts";
import {
  confirmExport,
  FakeExport,
  messagesAreGone,
  openExport,
  openParts,
  partButton,
  prepareButton,
} from "./export.ts";

// See startPageAxe.spec.ts.
test.use({ trace: "off" });

const TAGS = { tag: ["@pr", "@NFR-65"] };

const WORDS = {
  en: {
    empty: "There is nothing to export.",
    list: "You need all 2 files",
    runs: "Runs now",
    over: "The list of parts is no longer valid.",
    error: "The export cannot be prepared.",
    locked: "You have a list of parts of an export.",
  },
  de: {
    empty: "Es gibt nichts zu exportieren.",
    list: "Sie brauchen alle 2 Dateien",
    runs: "Läuft jetzt",
    over: "Die Liste der Teile gilt nicht mehr.",
    error: "Der Export kann nicht vorbereitet werden.",
    locked: "Sie haben eine Liste der Teile eines Exports.",
  },
};

for (const language of ["en", "de"] as const) {
  test.describe(() => {
    test.use({ locale: language === "en" ? "en-GB" : "de-CH" });
    const words = WORDS[language];

    test(
      `T-A11-01, T-A11-03 and T-A11-05 on the page of the export before the list: ${language}`,
      TAGS,
      async ({ page }) => {
        const service = new FakeExport();
        await service.start(page);
        await openExport(page);
        await expect(prepareButton(page, language)).toBeVisible();
        expect(await pageFaults(page, "P26")).toEqual([]);

        service.documents = 0;
        await page.reload();
        await expect(page.getByRole("main")).toContainText(words.empty);
        expect(await pageFaults(page, "P26")).toEqual([]);
      },
    );

    test(
      `T-A11-01, T-A11-03 and T-A11-05 on the parts of an export: ${language}`,
      TAGS,
      async ({ page }) => {
        const service = new FakeExport();
        await service.start(page);
        await page.clock.install();
        await openParts(page, language);
        const main = page.getByRole("main");
        await expect(main).toContainText(words.list);
        await messagesAreGone(page);
        expect(await pageFaults(page, "P26")).toEqual([]);

        await partButton(page, 1, language).click();
        await expect(main).toContainText(words.runs);
        service.isPartRunning = true;
        expect(await pageFaults(page, "P26")).toEqual([]);
      },
    );

    test(
      `T-A11-01, T-A11-03 and T-A11-05 on an export that is over, and on its error: ${language}`,
      TAGS,
      async ({ page }) => {
        const service = new FakeExport();
        await service.start(page);
        await page.clock.install();
        await openParts(page, language);
        const main = page.getByRole("main");
        service.list = "over";
        expectRefusal(page, { path: /^\/api\/exports\/[^/]+$/, status: 404 });
        await partButton(page, 2, language).click();
        await expect(main).toContainText(words.over);
        await messagesAreGone(page);
        expect(await pageFaults(page, "P26")).toEqual([]);

        service.list = "no";
        expectRefusal(page, { path: /^\/api\/exports$/, status: 500 });
        await prepareButton(page, language).click();
        await confirmExport(page, language);
        await expect(main).toContainText(words.error);
        await messagesAreGone(page);
        expect(await pageFaults(page, "P26")).toEqual([]);
      },
    );
  });
}
