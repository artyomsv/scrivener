import { pageFaults } from "../../fixtures/accessibility.ts";
import { expect, test } from "../../fixtures/listeners.ts";
import {
  chooseFiles,
  expectRefusedUpload,
  heic,
  openDocuments,
  openPanel,
  pdf,
  rowsOf,
  UploadService,
} from "./documents.ts";

// See startPageAxe.spec.ts.
test.use({ trace: "off" });

const TAGS = { tag: ["@pr", "@NFR-65"] };

const WORDS = {
  en: {
    noList: "The list of your documents is not ready yet.",
    stored: "Stored. Not read yet",
    full: "Your vault is full. No more files fit.",
  },
  de: {
    noList: "Die Liste Ihrer Dokumente ist noch nicht fertig.",
    stored: "Gespeichert. Noch nicht gelesen",
    full: "Ihr Tresor ist voll. Es passen keine weiteren Dateien hinein.",
  },
};

for (const language of ["en", "de"] as const) {
  test.describe(() => {
    test.use({ locale: language === "en" ? "en-GB" : "de-CH" });
    const words = WORDS[language];

    test(
      `T-A11-01, T-A11-03 and T-A11-05 on the documents page: ${language}`,
      TAGS,
      async ({ page }) => {
        await new UploadService().start(page);
        await openDocuments(page);
        await expect(page.getByRole("main")).toContainText(words.noList);
        expect(await pageFaults(page, "P05")).toEqual([]);
      },
    );

    test(
      `T-A11-01, T-A11-03 and T-A11-05 on the upload panel with files: ${language}`,
      TAGS,
      async ({ page }) => {
        const service = new UploadService();
        for (const name of ["TEST-2.pdf", "TEST-3.pdf", "TEST-4.pdf"]) {
          service.ways.set(name, "on its way");
        }
        service.ways.set("TEST-Voll.pdf", "vault_full");
        await service.start(page);
        await openDocuments(page);
        const panel = await openPanel(page);
        expectRefusedUpload(page, 422);
        // A stored file, three on their way, one that waits, and two refused ones with the notice at the top.
        await chooseFiles(page, panel, [
          pdf("TEST-1.pdf"),
          pdf("TEST-Voll.pdf"),
          pdf("TEST-2.pdf"),
          pdf("TEST-3.pdf"),
          pdf("TEST-4.pdf"),
          pdf("TEST-5.pdf"),
          heic("TEST-Foto-mit-einem-sehr-langen-Namen-ohne-Leerzeichen.heic"),
        ]);
        await expect(rowsOf(panel)).toHaveCount(7);
        await expect(rowsOf(panel).first()).toContainText(words.stored);
        await expect(panel).toContainText(words.full);
        expect(await pageFaults(page, "P05")).toEqual([]);
      },
    );
  });
}

test(
  "the upload panel works with the keyboard only, and the focus is never lost",
  TAGS,
  async ({ page }) => {
    const service = new UploadService();
    service.ways.set("TEST-2.pdf", "on its way");
    await service.start(page);
    await openDocuments(page);
    const opener = page.getByRole("button", { name: "Upload documents" });
    await opener.focus();
    await page.keyboard.press("Enter");
    const panel = page.getByRole("complementary");
    await expect(panel.getByRole("heading", { level: 2 })).toBeFocused();

    // The drop area is never the only way: the button opens the choice of the device.
    await panel.getByRole("button", { name: "Choose files" }).focus();
    const waiting = page.waitForEvent("filechooser");
    await page.keyboard.press("Enter");
    await (
      await waiting
    ).setFiles(
      ["TEST-1.pdf", "TEST-2.pdf", "TEST-Leer.pdf"].map((name) => ({
        name,
        mimeType: "",
        buffer: Buffer.from(name.includes("Leer") ? "" : "%PDF-1.4 TEST"),
      })),
    );
    await expect(rowsOf(panel)).toHaveCount(3);

    // The button goes away with its row. The focus stays in the list.
    await panel.getByRole("button", { name: "Remove TEST-Leer.pdf" }).focus();
    await page.keyboard.press("Enter");
    await expect(rowsOf(panel)).toHaveCount(2);
    const list = panel.getByRole("list", { name: "Chosen files" });
    await expect(list).toBeFocused();
    await panel.getByRole("button", { name: "Cancel TEST-2.pdf" }).focus();
    await page.keyboard.press("Space");
    await expect(rowsOf(panel)).toHaveCount(1);
    await expect(list).toBeFocused();

    // Tab does not leave the panel.
    for (let press = 0; press < 12; press += 1) {
      await page.keyboard.press("Tab");
      const isInside = await panel.evaluate((element) =>
        element.contains(document.activeElement),
      );
      expect(isInside).toBe(true);
    }
    // Escape closes it, and the focus goes back to the button that opened it. The file stays.
    await page.keyboard.press("Escape");
    await expect(panel).toHaveCount(0);
    await expect(opener).toBeFocused();
    await page.keyboard.press("Enter");
    await expect(rowsOf(panel)).toHaveCount(1);
  },
);
