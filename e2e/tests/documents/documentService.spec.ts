import { expect, test } from "../../fixtures/vaultUser.ts";
import {
  chooseAction,
  documentRows,
  expectConflict,
  openRename,
  savedBytes,
} from "./documentList.ts";
import {
  chooseFiles,
  openDocuments,
  rowsOf,
  withFilesOnDisk,
} from "./documents.ts";
import { makeVault } from "./newVault.ts";

// The list of P05 with the real service: a file goes in, is seen, gets a new name and comes back with the
// same bytes. documentList.spec.ts shows the states that the real service cannot be brought into.

/** The first bytes are enough for the service. The other ones must come back as they are. */
const CONTENT = `%PDF-1.4 TEST \u0000\u00ff\u0080 ${"0123456789".repeat(300)}`;

test(
  "T-DOC-06 a TEST- file is uploaded, seen, renamed in two tabs and saved again with its own bytes",
  { tag: ["@pr", "@FR-32", "@FR-35"] },
  async ({ page, makeUser, vaultCode }) => {
    const user = await makeUser("is set up");
    await test.step("the user makes a vault", () =>
      makeVault(page, user, vaultCode));

    /** The address of each call from here on. A query would be a part of it. */
    const addresses: string[] = [];
    page.context().on("request", (request) => {
      addresses.push(decodeURIComponent(request.url()));
    });

    await test.step("a file is uploaded, and the list shows its document", async () => {
      await openDocuments(page);
      await expect(
        page.getByRole("heading", { level: 2, name: "No documents yet." }),
      ).toBeVisible();
      const panel = page.getByRole("complementary");
      await withFilesOnDisk(
        [{ name: "TEST-Vertrag.pdf", content: CONTENT }],
        async (places) => {
          await chooseFiles(page, page.getByRole("main"), places);
          await expect(rowsOf(panel)).toContainText([
            /TEST-Vertrag\.pdf.*Stored\. Not read yet/,
          ]);
        },
      );
      await panel.getByRole("button", { name: "Done" }).click();
      await expect(panel).toHaveCount(0);
      // The document has the name of the file without its ending (part 05, section 3.3).
      await expect(documentRows(page)).toHaveText([/^TEST-Vertrag\D/]);
      await expect(
        page.getByRole("heading", { level: 2, name: "1 document" }),
      ).toBeVisible();
    });

    await test.step("the document gets a new name, and the service keeps it", async () => {
      const panel = await openRename(page, "TEST-Vertrag");
      await panel.getByRole("textbox", { name: /^Name/ }).fill("TEST-Miete");
      await panel.getByRole("button", { name: "Save" }).click();
      await expect(panel).toHaveCount(0);
      await expect(documentRows(page)).toHaveText([/^TEST-Miete\D/]);
      await page.reload();
      await expect(documentRows(page)).toHaveText([/^TEST-Miete\D/]);
    });

    await test.step("two tabs change the same document: the second one sees both names and decides", async () => {
      const mine = await openRename(page, "TEST-Miete");
      const field = mine.getByRole("textbox", { name: /^Name/ });
      await field.fill("TEST-mine");

      const other = await page.context().newPage();
      await openDocuments(other);
      const theirs = await openRename(other, "TEST-Miete");
      await theirs.getByRole("textbox", { name: /^Name/ }).fill("TEST-theirs");
      await theirs.getByRole("button", { name: "Save" }).click();
      await expect(documentRows(other)).toHaveText([/^TEST-theirs\D/]);

      // 409 version_conflict of the real service.
      expectConflict(page);
      await mine.getByRole("button", { name: "Save" }).click();
      await expect(mine).toContainText(
        "This was changed in another window or on another device.",
      );
      await expect(mine).toContainText('The name is now "TEST-theirs".');
      await expect(field).toHaveValue("TEST-mine");
      // Nothing was written over yet.
      await other.reload();
      await expect(documentRows(other)).toHaveText([/^TEST-theirs\D/]);

      await mine.getByRole("button", { name: "Save" }).click();
      await expect(mine).toHaveCount(0);
      await expect(documentRows(page)).toHaveText([/^TEST-mine\D/]);
      await other.reload();
      await expect(documentRows(other)).toHaveText([/^TEST-mine\D/]);
      await other.close();
    });

    await test.step("the original comes back with the same bytes and the name of the document", async () => {
      const saved = await savedBytes(page, () =>
        chooseAction(page, "TEST-mine", "Download original"),
      );
      expect(saved.name).toBe("TEST-mine.pdf");
      expect(saved.content).toBe(CONTENT);
      expect(saved.address).toMatch(/^blob:/);
    });

    // The name of a file or of a document is content of the vault: it is in no address.
    expect(addresses.filter((address) => address.includes("TEST-"))).toEqual(
      [],
    );
    expect(
      addresses.filter((address) =>
        /\/api\/documents\/[^/]+\/content$/.test(address),
      ),
    ).toHaveLength(1);
    expect(await vaultCode.places()).toEqual([]);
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
    expect(kept).not.toMatch(/TEST-(?:Vertrag|Miete|mine|theirs)/);
  },
);
