import { expect, test } from "../../fixtures/vaultUser.ts";
import {
  askToDelete,
  deleteDialog,
  documentRows,
  expectConflict,
  expectRefusedRemoval,
  openRename,
} from "./documentList.ts";
import {
  chooseFiles,
  openDocuments,
  rowsOf,
  withFilesOnDisk,
} from "./documents.ts";
import { makeVault } from "./newVault.ts";

// D-DELETE with the real service: a file goes in, its document is deleted, and it is gone for each tab.
// documentDelete.spec.ts shows the states that the real service cannot be brought into.

/** README, section 12: a calm tab asks every 15 seconds. The rest is for the answer and the new list. */
const ONE_INTERVAL = 15_000 + 2_000;

const CONTENT = `%PDF-1.4 TEST ${"0123456789".repeat(30)}`;
const LAST =
  "The file, its text and its values are deleted. Backups keep locked copies for max 35 days, or longer when the backup job stops.";

test(
  "FR-10 a TEST- file is uploaded and deleted: it is gone from the list, a second delete says so, a changed document is asked about again, and a second tab loses it within one interval",
  { tag: ["@pr"] },
  async ({ page, openVault, vaultCode }) => {
    test.setTimeout(60_000);
    await test.step("the vault of the worker is open", () =>
      openVault(makeVault));

    /** The address of each call from here on. */
    const addresses: string[] = [];
    page.context().on("request", (request) => {
      addresses.push(decodeURIComponent(request.url()));
    });

    await test.step("two files are uploaded, and the list shows their documents", async () => {
      await openDocuments(page);
      const panel = page.getByRole("complementary");
      await withFilesOnDisk(
        [
          { name: "TEST-Loeschen.pdf", content: CONTENT },
          { name: "TEST-Bleibt.pdf", content: `${CONTENT} 2` },
        ],
        async (places) => {
          await chooseFiles(page, page.getByRole("main"), places);
          await expect(rowsOf(panel)).toContainText([
            /Stored\. Not read yet/,
            /Stored\. Not read yet/,
          ]);
        },
      );
      await panel.getByRole("button", { name: "Done" }).click();
      await expect(panel).toHaveCount(0);
      await expect(documentRows(page)).toHaveCount(2);
      await expect(
        page.getByRole("heading", { level: 2, name: "2 documents" }),
      ).toBeVisible();
    });

    const other = await page.context().newPage();
    const theirs =
      await test.step("a second tab opens the same question and waits", async () => {
        await openDocuments(other);
        await expect(documentRows(other)).toHaveCount(2);
        return askToDelete(other, "TEST-Loeschen");
      });

    await test.step("the document is deleted: its row goes, a line says it, and the focus has a place", async () => {
      const dialog = await askToDelete(page, "TEST-Loeschen");
      // The file has one document, so the file goes too. The real service said so.
      await expect(dialog.getByRole("paragraph")).toHaveText([LAST]);
      await dialog.getByRole("button", { name: "Delete document" }).click();
      await expect(dialog).toHaveCount(0);
      await expect(documentRows(page)).toHaveText([/^TEST-Bleibt\D/]);
      await expect(
        page
          .getByRole("status")
          .filter({ hasText: "TEST-Loeschen is deleted." }),
      ).toHaveCount(1);
      await expect(
        page.getByRole("heading", { level: 2, name: "1 document" }),
      ).toBeFocused();
      // The service has it no more, also for a page that asks new.
      await page.reload();
      await expect(documentRows(page)).toHaveText([/^TEST-Bleibt\D/]);
    });

    await test.step("a second delete of the same document says: Already deleted", async () => {
      // 404 not_found of the real service.
      expectRefusedRemoval(other, "documents", 404);
      await theirs.getByRole("button", { name: "Delete document" }).click();
      await expect(theirs).toHaveCount(0);
      await expect(
        other.getByRole("status").filter({ hasText: "Already deleted." }),
      ).toHaveCount(1);
      await expect(documentRows(other)).toHaveText([/^TEST-Bleibt\D/]);
    });

    await test.step("a document that changed since the dialog opened is not deleted: the dialog reads again and asks again", async () => {
      const dialog = await askToDelete(page, "TEST-Bleibt");
      const form = await openRename(other, "TEST-Bleibt");
      await form.getByRole("textbox", { name: /^Name/ }).fill("TEST-Neu");
      await form.getByRole("button", { name: "Save" }).click();
      await expect(documentRows(other)).toHaveText([/^TEST-Neu\D/]);

      // 409 version_conflict of the real service.
      expectConflict(page);
      await dialog.getByRole("button", { name: "Delete document" }).click();
      const again = await deleteDialog(page, "Delete TEST-Neu?");
      await expect(again).toContainText(
        "This was changed in another window or on another device. Nothing was deleted.",
      );
      // Nothing was deleted: the other tab still gets it from the service.
      await other.reload();
      await expect(documentRows(other)).toHaveText([/^TEST-Neu\D/]);

      let loads = 0;
      other.on("load", () => {
        loads += 1;
      });
      await again.getByRole("button", { name: "Delete document" }).click();
      await expect(again).toHaveCount(0);
      await expect(
        page.getByRole("heading", { level: 2, name: "No documents yet." }),
      ).toBeVisible();
      await expect(
        page.getByRole("heading", { level: 1, name: "Documents" }),
      ).toBeFocused();
      // Nobody touches the second tab. Its own poll tells it, and no reload.
      await expect(
        other.getByRole("heading", { level: 2, name: "No documents yet." }),
      ).toBeVisible({ timeout: ONE_INTERVAL });
      expect(loads).toBe(0);
      await other.close();
    });

    // The name of a document is content of the vault: no address has it. A deletion names only the ID,
    // the version and the word about the scan.
    expect(addresses.filter((address) => address.includes("TEST-"))).toEqual(
      [],
    );
    const removals = addresses.filter((address) =>
      /\/api\/documents\/[^/]+\?/.test(address),
    );
    expect(removals).toHaveLength(4);
    for (const removal of removals) {
      expect(removal).toMatch(
        /\/api\/documents\/[0-9a-f-]{36}\?version=\d+&last=true$/,
      );
    }
    expect(await vaultCode.places()).toEqual([]);
  },
);
