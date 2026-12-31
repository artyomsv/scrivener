import path from "node:path";
import { expect, test } from "../../fixtures/listeners.ts";
import { takePicture } from "../../fixtures/picture.ts";
import { compareWithReference } from "../../fixtures/reference.ts";
import {
  askToDelete,
  deleteDialog,
  expectConflict,
  idOf,
  paper,
  upload,
} from "./documentList.ts";
import {
  chooseFiles,
  openDocuments,
  openPanel,
  pdf,
  rowsOf,
  UploadService,
} from "./documents.ts";

// T-REF-01 for D-DELETE. The reference shows the dialog over the home page, which is not built, and with
// a line about an AI provider, which the service does not give yet. So the built picture has the
// documents page behind it and one paragraph less.

const TAGS = { tag: ["@pr", "@NFR-65"] };
const PICTURES = path.join(import.meta.dirname, "../../test-results/pictures");

const NAMES = [
  "TEST-Lohnausweis-P1",
  "TEST-Kinderbetreuung",
  "TEST-Praemien-P1",
  "TEST-Zahnarztrechnung",
  "TEST-Brief",
];

function documents() {
  return NAMES.map((name, index) => paper(NAMES.length - index, name));
}

test(
  "T-REF-01 the dialog that deletes a document beside the reference, and in the dark theme",
  TAGS,
  async ({ page }) => {
    const service = new UploadService();
    service.list.documents = documents();
    await service.start(page);
    await page.setViewportSize({ width: 1280, height: 900 });
    await openDocuments(page);
    const dialog = await askToDelete(page, "TEST-Praemien-P1");
    await expect(dialog.getByRole("button")).toHaveText([
      "Delete document",
      "Cancel",
    ]);
    await expect(
      dialog.getByRole("button", { name: "Delete document" }),
    ).toBeEnabled();
    expect(
      await compareWithReference(page, "delete-document", "dialog"),
    ).toEqual(
      ["desktop-light", "phone-light"].map(
        (view) => `reference-delete-document-dialog-${view}.png`,
      ),
    );
    // The reference has no dark picture of a dialog. This one is for the eyes of a person.
    await page.emulateMedia({ colorScheme: "dark", reducedMotion: "reduce" });
    await page.setViewportSize({ width: 1280, height: 900 });
    await expect(dialog).toBeVisible();
    await takePicture(page, {
      path: path.join(
        PICTURES,
        "built-delete-document-dialog-desktop-dark.png",
      ),
      animations: "disabled",
      scale: "css",
    });
    expect(service.list.removals).toEqual([]);
  },
);

test(
  "T-REF-01 the dialog after version_conflict, with what goes now",
  TAGS,
  async ({ page }) => {
    const service = new UploadService();
    service.list.documents = documents().map((each) => ({
      ...each,
      sharesUpload: true,
    }));
    await service.start(page);
    await page.setViewportSize({ width: 1280, height: 900 });
    await openDocuments(page);
    const dialog = await askToDelete(page, "TEST-Praemien-P1");
    await expect(dialog).toContainText(
      "The original scan stays until its last document is deleted.",
    );
    expect(
      await compareWithReference(
        page,
        "delete-document",
        "dialog",
        "scan-stays",
      ),
    ).toHaveLength(2);
    // Somebody else deleted the other papers of the scan.
    service.list.documents = [paper(3, "TEST-Praemien-P1", { version: 2 })];
    expectConflict(page);
    await page.setViewportSize({ width: 1280, height: 900 });
    await dialog.getByRole("button", { name: "Delete document" }).click();
    await expect(dialog).toContainText(
      "This is the last document of the scan. The original scan is deleted too.",
    );
    await expect(
      dialog.getByRole("button", { name: "Delete document" }),
    ).toBeEnabled();
    // The reference has no dialog with a notice. Its nearest state is the plain dialog.
    expect(
      await compareWithReference(page, "delete-document", "dialog", "conflict"),
    ).toHaveLength(2);
    expect(service.list.removals).toHaveLength(1);
  },
);

test(
  "T-REF-01 the dialog that deletes a file beside the reference",
  TAGS,
  async ({ page }) => {
    const service = new UploadService();
    service.list.documents = documents();
    service.list.work = [
      {
        ...upload(4, "TEST-Passwort.pdf", "FAILED"),
        problem: "file_has_password",
      },
      upload(5, "TEST-Virus.pdf", "BLOCKED"),
    ];
    await service.start(page);
    await page.setViewportSize({ width: 1280, height: 900 });
    await openDocuments(page);
    await page
      .getByRole("group")
      .filter({ hasText: /^In work/ })
      .click();
    // The line "In work" with its buttons, as the state "failed" of the reference shows them.
    expect(
      await compareWithReference(page, "p05", "failed", "work-delete"),
    ).toEqual(["reference-p05-work-delete-desktop-light.png"]);
    await page.setViewportSize({ width: 1280, height: 900 });
    await page
      .getByRole("list", { name: "Files in work" })
      .getByRole("button", { name: "Delete TEST-Passwort.pdf" })
      .click();
    const dialog = await deleteDialog(page, "Delete TEST-Passwort.pdf?");
    await expect(
      dialog.getByRole("button", { name: "Delete file" }),
    ).toBeEnabled();
    expect(await compareWithReference(page, "delete-upload", "dialog")).toEqual(
      ["desktop-light", "phone-light"].map(
        (view) => `reference-delete-upload-dialog-${view}.png`,
      ),
    );
    expect(service.list.removals).toEqual([]);
  },
);

test.describe(() => {
  test.use({ locale: "de-CH" });

  test(
    "T-REF-01 the German dialog of the upload panel while it reads, with its answer, and at 320 px",
    TAGS,
    async ({ page }) => {
      const service = new UploadService();
      service.list.documents = documents();
      service.madeOf = [idOf(1), idOf(2)];
      const answer = Promise.withResolvers<undefined>();
      service.readWaits = answer.promise;
      await service.start(page);
      await openDocuments(page);
      const panel = await openPanel(page);
      await chooseFiles(page, panel, [pdf("TEST-Passwort.pdf")]);
      await rowsOf(panel)
        .getByRole("button", { name: /löschen$/ })
        .click();
      const dialog = await deleteDialog(page, "TEST-Passwort.pdf löschen?");
      await expect(dialog.getByRole("status")).toBeVisible();
      // The reference has no dialog that reads. Its nearest state is the plain dialog.
      expect(
        await compareWithReference(page, "delete-upload", "dialog", "reading"),
      ).toHaveLength(2);
      answer.resolve(undefined);
      await expect(
        dialog.getByRole("button", { name: "Datei und 2 Dokumente löschen" }),
      ).toBeEnabled();
      expect(
        await compareWithReference(page, "delete-upload", "dialog", "panel"),
      ).toHaveLength(2);
      await page.setViewportSize({ width: 320, height: 568 });
      await expect(dialog).toBeVisible();
      await takePicture(page, {
        path: path.join(PICTURES, "built-delete-upload-dialog-320-de.png"),
        animations: "disabled",
        scale: "css",
      });
      expect(service.list.removals).toEqual([]);
    },
  );
});
