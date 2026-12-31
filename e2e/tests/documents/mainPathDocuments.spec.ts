import { createHash } from "node:crypto";
import { expect, test } from "../../fixtures/vaultUser.ts";
import {
  askToDelete,
  chooseAction,
  documentRows,
  savedBytes,
} from "./documentList.ts";
import {
  chooseFiles,
  openDocuments,
  rowsOf,
  withFilesOnDisk,
} from "./documents.ts";
import { makeVault } from "./newVault.ts";

// The part of step 2d of the main path test (part 11, section 6.3; the ID is in open-tests.txt) with the real service: upload, list, download
// with the same hash, and delete. "View" comes with the page of one document (P06), which is not built.

/** The first bytes are enough for the service. The other ones must come back as they are. */
const CONTENT = `%PDF-1.4 TEST \u0000\u00ff\u0080 ${"0123456789".repeat(300)}`;

/** README, section 12: a calm tab asks every 15 seconds. The rest is for the answer and the new list. */
const ONE_INTERVAL = 15_000 + 2_000;

function hashOf(content: string): string {
  return createHash("sha256").update(content, "latin1").digest("hex");
}

test(
  "FR-10 the main path of step 2d: a TEST- file is uploaded, listed, saved with the same hash and deleted, and a second tab loses it within one interval",
  { tag: ["@pr", "@FR-10"] },
  async ({ page, makeUser, vaultCode }) => {
    test.setTimeout(60_000);
    const user = await makeUser("is set up");
    await test.step("the user makes a vault", () =>
      makeVault(page, user, vaultCode));

    await test.step("two files are uploaded, and the list shows their documents", async () => {
      await openDocuments(page);
      const panel = page.getByRole("complementary");
      await withFilesOnDisk(
        [
          { name: "TEST-Bleibt.pdf", content: `${CONTENT} 2` },
          { name: "TEST-Geht.pdf", content: CONTENT },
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
      await expect(documentRows(page)).toHaveCount(2);
    });

    await test.step("the original comes back with the same hash", async () => {
      const saved = await savedBytes(page, () =>
        chooseAction(page, "TEST-Geht", "Download original"),
      );
      expect(saved.name).toBe("TEST-Geht.pdf");
      expect(hashOf(saved.content)).toBe(hashOf(CONTENT));
    });

    await test.step("the document is deleted, and a second tab that nobody touches loses it within one interval", async () => {
      const other = await page.context().newPage();
      await openDocuments(other);
      await expect(documentRows(other)).toHaveCount(2);
      let loads = 0;
      other.on("load", () => {
        loads += 1;
      });

      const dialog = await askToDelete(page, "TEST-Geht");
      await dialog.getByRole("button", { name: "Delete document" }).click();
      await expect(dialog).toHaveCount(0);
      await expect(documentRows(page)).toHaveText([/^TEST-Bleibt\D/]);

      await expect(documentRows(other)).toHaveText([/^TEST-Bleibt\D/], {
        timeout: ONE_INTERVAL,
      });
      await expect(
        other.getByRole("heading", { level: 2, name: "1 document" }),
      ).toBeVisible();
      // Its own poll told it, and no reload.
      expect(loads).toBe(0);
      await other.close();
    });

    await test.step("the service has it no more", async () => {
      await page.reload();
      await expect(documentRows(page)).toHaveText([/^TEST-Bleibt\D/]);
    });
    expect(await vaultCode.places()).toEqual([]);
  },
);
