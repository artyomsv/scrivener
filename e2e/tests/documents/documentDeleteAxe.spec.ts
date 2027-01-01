import { pageFaults } from "../../fixtures/accessibility.ts";
import { expect, test } from "../../fixtures/listeners.ts";
import {
  askToDelete,
  deleteDialog,
  expectConflict,
  idOf,
  paper,
  unreadable,
} from "./documentList.ts";
import {
  chooseFiles,
  openDocuments,
  openPanel,
  pdf,
  rowsOf,
  UploadService,
} from "./documents.ts";

// T-A11-01, T-A11-03 and T-A11-05 for D-DELETE in both languages: axe in both themes, the keyboard, and
// 320 px. See startPageAxe.spec.ts.
test.use({ trace: "off" });

const TAGS = { tag: ["@pr", "@NFR-65"] };

const WORDS = {
  en: {
    title: "Delete TEST-Brief?",
    unread: "Delete this document?",
    oldKey:
      "This document cannot be read now. Nothing was deleted. Contact the operator.",
    send: "Delete document",
    goes: "The original scan is deleted too.",
    file: "Delete TEST-Brief.pdf?",
    sendAll: "Delete file and 2 documents",
  },
  de: {
    title: "TEST-Brief löschen?",
    unread: "Dieses Dokument löschen?",
    oldKey:
      "Dieses Dokument kann im Moment nicht gelesen werden. Es wurde nichts gelöscht. Wenden Sie sich an den Betreiber.",
    send: "Dokument löschen",
    goes: "Der Original-Scan wird auch gelöscht.",
    file: "TEST-Brief.pdf löschen?",
    sendAll: "Datei und 2 Dokumente löschen",
  },
};

for (const language of ["en", "de"] as const) {
  test.describe(() => {
    test.use({ locale: language === "en" ? "en-GB" : "de-CH" });
    const words = WORDS[language];

    test(
      `T-A11-01, T-A11-03 and T-A11-05 on the dialog that deletes a document: ${language}`,
      TAGS,
      async ({ page }) => {
        await new UploadService().start(page);
        await openDocuments(page);
        await askToDelete(page, "TEST-Brief", words.title);
        expect(await pageFaults(page, "P05")).toEqual([]);
      },
    );

    test(
      `T-A11-01, T-A11-03 and T-A11-05 on the dialog with its warning, and after a conflict: ${language}`,
      TAGS,
      async ({ page }) => {
        const service = new UploadService();
        service.list.documents = [
          unreadable(2, "oldKeyMissing"),
          paper(1, "TEST-Brief", { sharesUpload: true }),
        ];
        await service.start(page);
        await openDocuments(page);
        await askToDelete(page, words.oldKey, words.unread);
        expect(await pageFaults(page, "P05")).toEqual([]);
        await page.keyboard.press("Escape");

        const dialog = await askToDelete(page, "TEST-Brief", words.title);
        service.list.documents = [paper(1, "TEST-Brief", { version: 2 })];
        expectConflict(page);
        await dialog.getByRole("button", { name: words.send }).click();
        await expect(dialog).toContainText(words.goes);
        expect(await pageFaults(page, "P05")).toEqual([]);
      },
    );

    test(
      `T-A11-01, T-A11-03 and T-A11-05 on the dialog that deletes a file, while it reads and with its longest button: ${language}`,
      TAGS,
      async ({ page }) => {
        const service = new UploadService();
        service.madeOf = [idOf(1), idOf(2)];
        const answer = Promise.withResolvers<undefined>();
        service.readWaits = answer.promise;
        await service.start(page);
        await openDocuments(page);
        const panel = await openPanel(page);
        await chooseFiles(page, panel, [pdf("TEST-Brief.pdf")]);
        await rowsOf(panel)
          .getByRole("button", { name: /^(Delete|.* löschen$)/ })
          .click();
        const dialog = await deleteDialog(page, words.file);
        await expect(dialog.getByRole("status")).toBeVisible();
        expect(await pageFaults(page, "P05")).toEqual([]);
        answer.resolve(undefined);
        await expect(
          dialog.getByRole("button", { name: words.sendAll }),
        ).toBeEnabled();
        expect(await pageFaults(page, "P05")).toEqual([]);
      },
    );
  });
}
