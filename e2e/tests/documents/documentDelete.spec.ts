import { expect, test } from "../../fixtures/listeners.ts";
import {
  askToDelete,
  deleteDialog,
  documentRows,
  expectConflict,
  expectRefusedRemoval,
  idOf,
  paper,
  unreadable,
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

// D-DELETE on page P05 (part 08, section 14.6) in the real app. This file answers the calls, and its
// service deletes only what the dialog said, as the real one. documentDeleteService.spec.ts works with
// the real service.

const TAGS = { tag: ["@pr", "@FR-10"] };

const BACKUPS = "Backups keep locked copies for max 35 days.";
const LAST = `The file, its text and its values are deleted. ${BACKUPS}`;
const STAYS = "The original scan stays until its last document is deleted.";
const GOES =
  "This is the last document of the scan. The original scan is deleted too.";

function removalOf(count: number, query: string): string {
  return `/api/documents/${idOf(count)}?${query}`;
}

test(
  "FR-10 Cancel, Escape and a click outside delete nothing, and the focus goes back to the menu",
  TAGS,
  async ({ page }) => {
    const service = new UploadService();
    await service.start(page);
    await openDocuments(page);
    const opener = page.getByRole("button", {
      name: "Actions for TEST-Brief",
    });
    for (const leave of [
      () => page.getByRole("button", { name: "Cancel" }).click(),
      () => page.keyboard.press("Escape"),
    ]) {
      const dialog = await askToDelete(page, "TEST-Brief");
      await expect(dialog).toContainText(LAST);
      await leave();
      await expect(dialog).toHaveCount(0);
      await expect(opener).toBeFocused();
    }
    const dialog = await askToDelete(page, "TEST-Brief");
    // The upper left corner of the window is outside of the dialog.
    await page.mouse.click(5, 5);
    await expect(dialog).toBeVisible();
    // The click takes the focus, and the dialog takes it back with the next picture. A test is faster than
    // that, and its key would go to the page.
    await expect(dialog.getByRole("heading")).toBeFocused();
    await page.keyboard.press("Escape");
    await expect(dialog).toHaveCount(0);
    expect(service.list.removals).toEqual([]);
    await expect(documentRows(page)).toHaveCount(3);
  },
);

test(
  "FR-10 and T-A11-02 one press deletes what the dialog said: the row goes, a line says it, and the focus is on the heading of the list",
  TAGS,
  async ({ page }) => {
    const service = new UploadService();
    await service.start(page);
    await openDocuments(page);
    const dialog = await askToDelete(page, "TEST-Brief");
    await expect(dialog.getByRole("paragraph")).toHaveText([LAST]);
    await expect(dialog.getByRole("button")).toHaveText([
      "Delete document",
      "Cancel",
    ]);
    // Two presses, as a double click. The service gets one call.
    await dialog.getByRole("button", { name: "Delete document" }).dblclick();
    await expect(dialog).toHaveCount(0);
    await expect(documentRows(page)).toHaveText([
      /^TEST-Lohnausweis/,
      /^TEST-Zinsausweis/,
    ]);
    // The toast, and the same words for a screen reader.
    await expect(
      page.getByRole("status").filter({ hasText: "TEST-Brief is deleted." }),
    ).toHaveCount(1);
    console.log("MEASURE focus", await page.evaluate(async () => {
      await new Promise((r) => { setTimeout(r, 300); });
      const a = document.activeElement;
      return [a?.localName, a?.id, String(getSelection())].join("|");
    }));
    await expect(
      page.getByRole("heading", { level: 2, name: "2 documents" }),
    ).toBeFocused();
    expect(service.list.removals).toEqual([
      removalOf(1, "version=1&last=true"),
    ]);
  },
);

test(
  "FR-10 after version_conflict the dialog reads again and asks again: the scan that stayed before goes now, and nothing is sent in between",
  TAGS,
  async ({ page }) => {
    const service = new UploadService();
    service.list.documents = [
      paper(2, "TEST-Seite-2", { uploadId: idOf(1001), sharesUpload: true }),
      paper(1, "TEST-Seite-1", { uploadId: idOf(1001), sharesUpload: true }),
    ];
    await service.start(page);
    await openDocuments(page);
    const dialog = await askToDelete(page, "TEST-Seite-1");
    await expect(dialog).toContainText(STAYS);

    // On another device somebody deletes the other paper of the scan, and gives this one a new name.
    service.list.documents = [
      paper(1, "TEST-Seite-neu", { uploadId: idOf(1001), version: 2 }),
    ];
    expectConflict(page);
    await dialog.getByRole("button", { name: "Delete document" }).click();
    const again = await deleteDialog(page, "Delete TEST-Seite-neu?");
    await expect(again).toContainText(
      "This was changed in another window or on another device. Nothing was deleted.",
    );
    await expect(again).toContainText(LAST);
    await expect(again).toContainText(GOES);
    await expect(again).not.toContainText(STAYS);
    // The person has not seen this form before, so the service got only the first call.
    expect(service.list.removals).toEqual([
      removalOf(1, "version=1&last=false"),
    ]);
    await expect(documentRows(page)).toHaveCount(1);

    await again.getByRole("button", { name: "Delete document" }).click();
    await expect(again).toHaveCount(0);
    expect(service.list.removals).toEqual([
      removalOf(1, "version=1&last=false"),
      removalOf(1, "version=2&last=true"),
    ]);
    // The last document is gone, so the page has no list. The focus is on the heading of the page.
    await expect(
      page.getByRole("heading", { level: 2, name: "No documents yet." }),
    ).toBeVisible();
    await expect(
      page.getByRole("heading", { level: 1, name: "Documents" }),
    ).toBeFocused();
  },
);

test(
  "not_found after a deletion is no fault: Already deleted, and the row goes",
  TAGS,
  async ({ page }) => {
    const service = new UploadService();
    await service.start(page);
    await openDocuments(page);
    const dialog = await askToDelete(page, "TEST-Brief");
    // An earlier call did it, or another device.
    service.list.documents = service.list.documents.slice(0, 2);
    expectRefusedRemoval(page, "documents", 404);
    await dialog.getByRole("button", { name: "Delete document" }).click();
    await expect(dialog).toHaveCount(0);
    await expect(
      page.getByRole("status").filter({ hasText: "Already deleted." }),
    ).toHaveCount(1);
    await expect(page.getByRole("main")).not.toContainText("does not exist");
    await expect(documentRows(page)).toHaveCount(2);
    await expect(
      page.getByRole("heading", { level: 2, name: "2 documents" }),
    ).toBeFocused();
  },
);

test(
  "a file with a virus and a document that does not open can be deleted, and the dialog says what nobody can save any more",
  TAGS,
  async ({ page }) => {
    const service = new UploadService();
    service.list.documents = [
      unreadable(3, "oldKeyMissing"),
      unreadable(2, "contentDamaged"),
      paper(1, "TEST-Brief", { readingState: "BLOCKED" }),
    ];
    await service.start(page);
    await openDocuments(page);
    await expect(documentRows(page)).toContainText([
      "This document cannot be read now.",
      "This document cannot be read.",
      "Virus found. The file can only be deleted",
    ]);

    const virus = await askToDelete(page, "TEST-Brief");
    await virus.getByRole("button", { name: "Delete document" }).click();
    await expect(documentRows(page)).toHaveCount(2);

    const lost = await askToDelete(
      page,
      "This document cannot be read now. Nothing was deleted. Contact the operator.",
      "Delete this document?",
    );
    await expect(lost).toContainText(
      "This cannot be read now. The operator can perhaps still save it. If you delete it, nobody can save it any more.",
    );
    await lost.getByRole("button", { name: "Delete document" }).click();
    await expect(documentRows(page)).toHaveCount(1);

    const damaged = await askToDelete(
      page,
      "This document cannot be read. The other documents are not affected. Contact the operator.",
      "Delete this document?",
    );
    await expect(damaged).toContainText(
      "This cannot be read, so nobody knows its name.",
    );
    await damaged.getByRole("button", { name: "Delete document" }).click();
    await expect(
      page.getByRole("heading", { level: 2, name: "No documents yet." }),
    ).toBeVisible();
    expect(service.list.removals).toEqual(
      [1, 3, 2].map((count) => removalOf(count, "version=1&last=true")),
    );
  },
);

test(
  "the line In work deletes a file: two papers of one scan go together, and the dialog says so before the press",
  TAGS,
  async ({ page }) => {
    const service = new UploadService();
    const scan = {
      ...upload(1, "TEST-Scan.pdf", "FAILED"),
      problem: "file_damaged",
      version: 3,
      documentIds: [idOf(1), idOf(2)],
    };
    service.list.documents = [
      paper(3, "TEST-Bleibt"),
      paper(2, "TEST-Seite-2", { uploadId: scan.id, sharesUpload: true }),
      paper(1, "TEST-Seite-1", { uploadId: scan.id, sharesUpload: true }),
    ];
    service.list.work = [
      scan,
      upload(2, "TEST-Virus.pdf", "BLOCKED"),
      upload(3, "TEST-Liest.pdf", "READING"),
    ];
    await service.start(page);
    await openDocuments(page);
    const line = page.getByRole("group").filter({ hasText: /^In work/ });
    await line.click();
    const work = page.getByRole("list", { name: "Files in work" });
    // A file that is read now has no "Delete" here.
    await expect(work.getByRole("button")).toHaveText(["Delete", "Delete"]);

    await work.getByRole("button", { name: "Delete TEST-Scan.pdf" }).click();
    const both = await deleteDialog(page, "Delete TEST-Scan.pdf?");
    await expect(both.getByRole("paragraph")).toHaveText([
      `The file and its 2 documents are deleted, with their texts and their values. ${BACKUPS}`,
    ]);
    await both
      .getByRole("button", { name: "Delete file and 2 documents" })
      .click();
    await expect(both).toHaveCount(0);
    await expect(documentRows(page)).toHaveText([/^TEST-Bleibt/]);
    await expect(
      page.getByRole("heading", { level: 2, name: "1 document" }),
    ).toBeFocused();

    await work.getByRole("button", { name: "Delete TEST-Virus.pdf" }).click();
    const virus = await deleteDialog(page, "Delete TEST-Virus.pdf?");
    await expect(virus.getByRole("paragraph")).toHaveText([
      `The file is deleted. It never became a document. ${BACKUPS}`,
    ]);
    await virus.getByRole("button", { name: "Delete file" }).click();
    await expect(virus).toHaveCount(0);
    await expect(work.getByRole("listitem")).toHaveText([
      "TEST-Liest.pdf Reading",
    ]);
    expect(service.list.removals).toEqual([
      `/api/uploads/${scan.id}?version=3&documents=2`,
      `/api/uploads/${idOf(2002)}?version=1&documents=0`,
    ]);
  },
);

test(
  "the upload panel deletes a stored file: the dialog reads from the service what goes, the row goes, and the focus stays in the list",
  TAGS,
  async ({ page }) => {
    const service = new UploadService();
    await service.start(page);
    await openDocuments(page);
    const panel = await openPanel(page);
    await chooseFiles(page, panel, [pdf("TEST-Brief.pdf"), pdf("TEST-2.pdf")]);
    await expect(rowsOf(panel)).toContainText([
      "Stored. Not read yet",
      "Stored. Not read yet",
    ]);
    const reads = service.reads;
    await panel.getByRole("button", { name: "Delete TEST-Brief.pdf" }).click();
    const dialog = await deleteDialog(page, "Delete TEST-Brief.pdf?");
    await expect(dialog.getByRole("paragraph")).toHaveText([
      `The file is deleted. It never became a document. ${BACKUPS}`,
    ]);
    // The panel had only the ID. What goes comes from the service.
    expect(service.reads).toBe(reads + 1);
    expect(service.list.removals).toEqual([]);
    await dialog.getByRole("button", { name: "Delete file" }).click();
    await expect(dialog).toHaveCount(0);
    await expect(rowsOf(panel)).toHaveText([/^TEST-2\.pdf/]);
    await expect(
      panel.getByRole("list", { name: "Chosen files" }),
    ).toBeFocused();
    expect(service.list.removals).toHaveLength(1);
    expect(service.list.removals[0]).toMatch(
      /^\/api\/uploads\/[^/]+\?version=1&documents=0$/,
    );
  },
);
