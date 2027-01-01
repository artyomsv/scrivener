import { expect, test } from "../../fixtures/listeners.ts";
import {
  chooseAction,
  documentRows,
  expectConflict,
  idOf,
  openRename,
  ORIGINAL,
  paper,
  savedBytes,
  unreadable,
  upload,
} from "./documentList.ts";
import { openDocuments, UploadService } from "./documents.ts";

// The list of page P05 (part 08) in the real app. This file answers its calls, so each state of a
// document can be shown. documentService.spec.ts works with the real service.

const TAGS = { tag: ["@pr"] };

test(
  "the list shows name, state and upload time, and nothing that the app cannot do yet",
  TAGS,
  async ({ page }) => {
    const service = new UploadService();
    await service.start(page);
    await openDocuments(page);
    await expect(documentRows(page)).toContainText([
      /TEST-Lohnausweis.*Read.*10\.01\.1970, \d\d:00/,
      /TEST-Zinsausweis.*Reading.*10\.01\.1970/,
      /TEST-Brief.*Stored\. Not read yet.*10\.01\.1970/,
    ]);
    await expect(
      page.getByRole("heading", { level: 2, name: "3 documents" }),
    ).toBeVisible();
    // The first form of the list: the default order and no filter (part 03, section 10).
    expect(service.list.queries).toEqual([{ offset: 0, limit: 50 }]);

    const main = page.getByRole("main");
    await expect(main.getByRole("checkbox")).toHaveCount(0);
    await expect(main.getByRole("link")).toHaveCount(0);
    await expect(main.getByRole("combobox")).toHaveCount(0);
    await expect(main).not.toContainText(/Filter|Sort|Delete/);
    await page.getByRole("button", { name: "Actions for TEST-Brief" }).click();
    // The page of one document is not built, so the menu has no way to it.
    await expect(page.getByRole("menuitem")).toHaveText([
      "Rename",
      "Download original",
      "Delete",
    ]);
  },
);

test(
  "the page of the list is in the address, and nothing else is",
  TAGS,
  async ({ page }) => {
    const service = new UploadService();
    service.list.documents = Array.from({ length: 51 }, (_, index) =>
      paper(51 - index, `TEST-Beleg-${String(51 - index)}`),
    );
    await service.start(page);
    await openDocuments(page);
    await expect(documentRows(page)).toHaveCount(50);
    const pages = page.getByRole("navigation", { name: "Pages" });
    await expect(pages).toContainText("1 of 2");
    await expect(pages).toContainText("51 documents");

    await pages.getByRole("button", { name: "Next" }).click();
    await expect(documentRows(page)).toHaveText([/^TEST-Beleg-1\D/]);
    expect(new URL(page.url()).search).toBe("?page=2");
    await expect(pages).toContainText("2 of 2");
    expect(service.list.queries.at(-1)).toEqual({ offset: 50, limit: 50 });
    // The focus is not lost with the rows of the page before.
    expect(
      await page.evaluate(() => document.activeElement !== document.body),
    ).toBe(true);

    // A reload shows the same page of the list, and "Back" the one before.
    await page.reload();
    await expect(documentRows(page)).toHaveText([/^TEST-Beleg-1\D/]);
    await pages.getByRole("button", { name: "Previous" }).click();
    await expect(documentRows(page)).toHaveCount(50);
    expect(new URL(page.url()).search).toBe("");
    await page.goBack();
    await expect(documentRows(page)).toHaveCount(1);
  },
);

test(
  "the list ends by total: a short page is not the last one",
  TAGS,
  async ({ page }) => {
    const service = new UploadService();
    // A document went while the service read the page, so it has fewer rows than its limit.
    service.list.total = 51;
    await service.start(page);
    await openDocuments(page);
    await expect(documentRows(page)).toHaveCount(3);
    const pages = page.getByRole("navigation", { name: "Pages" });
    await expect(pages).toContainText("1 of 2");
    await expect(
      page.getByRole("heading", { level: 2, name: "51 documents" }),
    ).toBeVisible();
    await pages.getByRole("button", { name: "Next" }).click();
    await expect
      .poll(() => service.list.queries.at(-1))
      .toEqual({ offset: 50, limit: 50 });
    // A page without rows is no empty vault.
    await expect(page.getByRole("main")).toContainText(
      "This page of the list has no documents.",
    );
    await expect(page.getByRole("main")).not.toContainText("No documents yet.");
  },
);

test(
  "T-DOC-06 after version_conflict the form shows the other name, keeps the typed one and asks again",
  TAGS,
  async ({ page }) => {
    const service = new UploadService();
    await service.start(page);
    await openDocuments(page);
    const panel = await openRename(page, "TEST-Brief");
    const field = panel.getByRole("textbox", { name: /^Name/ });
    await expect(field).toHaveValue("TEST-Brief");
    await field.fill("TEST-mine");

    service.list.renameElsewhere(1, "TEST-theirs");
    expectConflict(page);
    await panel.getByRole("button", { name: "Save" }).click();
    await expect(panel).toContainText(
      "This was changed in another window or on another device.",
    );
    await expect(panel).toContainText('The name is now "TEST-theirs".');
    await expect(field).toHaveValue("TEST-mine");
    // Nothing was written over.
    expect(service.list.documents.at(-1)?.name).toBe("TEST-theirs");

    await panel.getByRole("button", { name: "Save" }).click();
    await expect(panel).toHaveCount(0);
    await expect(documentRows(page).last()).toContainText("TEST-mine");
    // The second press sent the version that the person saw then.
    expect(service.list.changes).toEqual([
      { id: idOf(1), version: 1, name: "TEST-mine" },
      { id: idOf(1), version: 2, name: "TEST-mine" },
    ]);
  },
);

test(
  "T-DOC-06 a document that moved to the next page of the list is found after version_conflict",
  TAGS,
  async ({ page }) => {
    const service = new UploadService();
    service.list.documents = Array.from({ length: 50 }, (_, index) =>
      paper(50 - index, `TEST-Beleg-${String(50 - index)}`),
    );
    await service.start(page);
    await openDocuments(page);
    await expect(documentRows(page)).toHaveCount(50);
    const panel = await openRename(page, "TEST-Beleg-1");
    const field = panel.getByRole("textbox", { name: /^Name/ });
    await field.fill("TEST-mine");

    // On another device one file is uploaded, and this document gets a name. It was the last row of the
    // first page, and it is now the first row of the second one.
    service.list.documents.unshift(paper(51, "TEST-Beleg-51"));
    service.list.renameElsewhere(1, "TEST-theirs");
    expectConflict(page);
    await panel.getByRole("button", { name: "Save" }).click();
    await expect(panel).toContainText('The name is now "TEST-theirs".');
    // The document exists, so the form does not say that it is gone.
    await expect(panel).not.toContainText("This does not exist");
    await expect(field).toHaveValue("TEST-mine");
    expect(service.list.queries).toContainEqual({ offset: 50, limit: 50 });
    expect(service.list.documents.at(-1)?.name).toBe("TEST-theirs");

    await panel.getByRole("button", { name: "Save" }).click();
    await expect(panel).toHaveCount(0);
    expect(service.list.changes).toEqual([
      { id: idOf(1), version: 1, name: "TEST-mine" },
      { id: idOf(1), version: 2, name: "TEST-mine" },
    ]);
    expect(service.list.documents.at(-1)?.name).toBe("TEST-mine");
  },
);

test(
  "a new name works with the keyboard only, and the focus is never lost",
  TAGS,
  async ({ page }) => {
    const service = new UploadService();
    await service.start(page);
    await openDocuments(page);
    const opener = page.getByRole("button", {
      name: "Actions for TEST-Brief",
    });
    await opener.focus();
    await page.keyboard.press("Enter");
    await expect(page.getByRole("menuitem", { name: "Rename" })).toBeFocused();
    await page.keyboard.press("Enter");
    const panel = page.getByRole("complementary");
    const field = panel.getByRole("textbox", { name: /^Name/ });
    await expect(field).toBeFocused();

    await page.keyboard.press("Control+A");
    await page.keyboard.type("TEST-Brief vom Amt");
    await page.keyboard.press("Enter");
    await expect(panel).toHaveCount(0);
    await expect(documentRows(page).last()).toContainText("TEST-Brief vom Amt");
    expect(service.list.changes).toEqual([
      { id: idOf(1), version: 1, name: "TEST-Brief vom Amt" },
    ]);
    // The row has a new name, and its button has the focus again.
    await expect(
      page.getByRole("button", { name: "Actions for TEST-Brief vom Amt" }),
    ).toBeFocused();

    // An empty name stays in the form with its reason, and nothing is sent.
    await page.keyboard.press("Enter");
    await expect(page.getByRole("menuitem", { name: "Rename" })).toBeFocused();
    await page.keyboard.press("Enter");
    await expect(field).toBeFocused();
    await page.keyboard.press("Control+A");
    await page.keyboard.press("Delete");
    await page.keyboard.press("Enter");
    await expect(panel).toContainText("Name: Fill in this field.");
    expect(service.list.changes).toHaveLength(1);
  },
);

test(
  "T-UIX-04 the original is saved with the name of the document, and no address, header, title or storage has the name",
  { tag: [...TAGS.tag, "@NFR-67"] },
  async ({ page }) => {
    const service = new UploadService();
    service.list.documents = [paper(1, "CANARY-name")];
    await service.start(page);
    /** The address of each call from here on. */
    const addresses: string[] = [];
    page.on("request", (request) => {
      addresses.push(decodeURIComponent(request.url()));
    });
    await openDocuments(page);
    const saved = await savedBytes(page, () =>
      chooseAction(page, "CANARY-name", "Download original"),
    );
    // The browser gets the name only in the page, and the bytes are those of the service.
    expect(saved.name).toBe("CANARY-name.pdf");
    expect(saved.content).toBe(ORIGINAL);
    expect(saved.address).toMatch(/^blob:/);
    expect(saved.address).not.toContain("CANARY");
    expect(service.list.downloads).toHaveLength(1);
    expect(service.list.downloads.join("\n")).not.toContain("CANARY");
    expect(addresses.join("\n")).not.toContain("CANARY");
    // An original is only saved. It opens in no tab, and the page stays.
    expect(page.context().pages()).toHaveLength(1);
    await expect(page).toHaveURL(/\/documents$/);
    const kept = await page.evaluate(() =>
      JSON.stringify([
        Object.entries(localStorage),
        Object.entries(sessionStorage),
        document.cookie,
        history.state,
        window.name,
        document.title,
      ]),
    );
    expect(kept).not.toContain("CANARY");
  },
);

test(
  "a document or a file that cannot be read has its own words, and its menu only deletes",
  TAGS,
  async ({ page }) => {
    const service = new UploadService();
    service.list.documents = [
      unreadable(4, "contentDamaged"),
      { ...unreadable(3, "contentDamaged"), name: "TEST-Name bleibt" },
      unreadable(2, "oldKeyMissing"),
      paper(1, "TEST-Brief", { readingState: "BLOCKED" }),
    ];
    service.list.work = [
      upload(1, "TEST-Scan.pdf", "READING"),
      upload(2, "TEST-Foto.jpg", "STORED"),
      { ...upload(3, "TEST-Kaputt.pdf", "FAILED"), problem: "file_damaged" },
      upload(4, "TEST-Unterwegs.pdf", "RECEIVING"),
    ];
    await service.start(page);
    await openDocuments(page);
    await expect(documentRows(page)).toContainText([
      "This document cannot be read. The other documents are not affected. Contact the operator.",
      /TEST-Name bleibt.*This file cannot be read\. The other files are not affected\. Contact the operator\./,
      "This document cannot be read now. Nothing was deleted. Contact the operator.",
      /TEST-Brief.*Virus found\. The file can only be deleted/,
    ]);
    // Nobody may write over a record that does not open: it can only go. A file with a virus is not sent.
    await expect(page.getByRole("table").getByRole("button")).toHaveCount(4);
    await page
      .getByRole("button", {
        name: "Actions for This document cannot be read now. Nothing was deleted. Contact the operator.",
      })
      .click();
    await expect(page.getByRole("menuitem")).toHaveText(["Delete"]);
    await page.keyboard.press("Escape");
    await page.getByRole("button", { name: "Actions for TEST-Brief" }).click();
    await expect(page.getByRole("menuitem")).toHaveText(["Rename", "Delete"]);
    await page.keyboard.press("Escape");

    // The line above the list. A file on its way is in the upload panel and not here.
    const line = page.getByRole("group").filter({ hasText: /^In work/ });
    await expect(line).toContainText(
      "In work (3): 1 is read now, 1 waits, 1 failed",
    );
    // Closed, only its first line is there, so the press goes to it.
    await line.click();
    await expect(
      page.getByRole("list", { name: "Files in work" }).getByRole("listitem"),
    ).toHaveText([
      "TEST-Scan.pdf Reading",
      // A file that waits or that failed can be deleted here. One that is read now cannot.
      /^TEST-Foto\.jpg Stored\. Not read yet\s*Delete$/,
      /^TEST-Kaputt\.pdf Reading failed: \S.*Delete$/,
    ]);
  },
);
