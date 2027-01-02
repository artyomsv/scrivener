import { createHash } from "node:crypto";
import type { Page } from "@playwright/test";
import { KEY_REQUEST } from "../../fixtures/codeSearch.ts";
import {
  expectOpened,
  expectPage,
  type LoginLanguage,
  me,
} from "../../fixtures/login.ts";
import type { VaultCode } from "../../fixtures/vaultCode.ts";
import { expect, test } from "../../fixtures/vaultUser.ts";
import {
  askToDelete,
  chooseAction,
  documentRows,
  savedBytes,
} from "../documents/documentList.ts";
import {
  chooseFiles,
  openDocuments,
  rowsOf,
  withFilesOnDisk,
} from "../documents/documents.ts";
import { makeVault } from "../documents/newVault.ts";
import { expectNowhere } from "../lock/lock.ts";
import { partName } from "../settings/export.ts";
import { load, makeList, namesIn, textIn } from "../settings/exportParts.ts";
import { press } from "../setup/setup.ts";

// The main path (part 11, section 6.3), with the real service and without a break. Each build step adds its
// part here, see README.md of this project. The test T-UIX-01 is this path with all parts of the MVP. Its
// ID comes into the title with the last one, and until then it is in open-tests.txt. "View" comes with the
// page of one document (P06), which is not built.

/** The first bytes are enough for the service. The other ones must come back as they are. */
const CONTENT = `%PDF-1.4 TEST \u0000\u00ff\u0080 ${"0123456789".repeat(300)}`;
const STAYS = `${CONTENT} 2`;

const WORDS = {
  en: {
    lock: "Lock now",
    locked: "You locked your vault.",
    code: "Vault code",
    unlock: "Unlock",
    stored: /Stored\. Not read yet/,
    done: "Done",
    download: "Download original",
    title: "Delete TEST-Geht?",
    remove: "Delete document",
    settings: "Settings",
  },
  de: {
    lock: "Jetzt sperren",
    locked: "Sie haben Ihren Tresor gesperrt.",
    code: "Tresorcode",
    unlock: "Entsperren",
    stored: /Gespeichert\. Noch nicht gelesen/,
    done: "Fertig",
    download: "Original herunterladen",
    title: "TEST-Geht löschen?",
    remove: "Dokument löschen",
    settings: "Einstellungen",
  },
} as const;

type Words = (typeof WORDS)[LoginLanguage];

/** The set-up shows the vault code first and the recovery key after it. */
const VAULT_CODE = 0;

function hashOf(content: string): string {
  return createHash("sha256").update(content, "latin1").digest("hex");
}

async function lock(page: Page, words: Words): Promise<void> {
  await page
    .getByRole("button", { name: words.lock, exact: true })
    .first()
    .click();
  await expectPage(page, "/unlock");
  await expect(page.getByRole("main")).toContainText(words.locked);
  // Also the service says it.
  await expect.poll(async () => (await me(page)).appState).toBe("LOCKED");
}

/** The page sends the unlock key once and the vault code never. "path" is the page that then opens. */
async function unlock(
  page: Page,
  words: Words,
  vaultCode: VaultCode,
  path: `/${string}`,
): Promise<void> {
  const holders = await vaultCode.keyRequestsOf(async () => {
    await vaultCode.enter(
      page.getByLabel(words.code, { exact: true }),
      "password app",
      VAULT_CODE,
    );
    await press(page, words.unlock);
    await expectPage(page, path);
  });
  expect(holders).toEqual([KEY_REQUEST]);
  expect((await me(page)).appState).toBe("OPEN");
  expect(await vaultCode.places()).toEqual([]);
}

for (const language of ["en", "de"] as const) {
  test(
    `T-VCO-02 the main path from the first login to the second unlock: ${language}`,
    { tag: ["@pr", "@no-repeat", "@FR-02"] },
    async ({ page, makeUser, vaultCode }) => {
      test.setTimeout(60_000);
      const words = WORDS[language];
      const user = await makeUser("is set up");

      await test.step("a new user logs in and makes a vault with both keys", async () => {
        await makeVault(page, user, vaultCode, language);
        await expectOpened(page, user);
      });

      await test.step("the user locks the vault", () => lock(page, words));

      await test.step("the vault code opens it", () =>
        unlock(page, words, vaultCode, "/"));

      await test.step("two files are uploaded, and the list shows their documents", async () => {
        await openDocuments(page);
        const panel = page.getByRole("complementary");
        await withFilesOnDisk(
          [
            { name: "TEST-Bleibt.pdf", content: STAYS },
            { name: "TEST-Geht.pdf", content: CONTENT },
          ],
          async (places) => {
            await chooseFiles(page, page.getByRole("main"), places);
            await expect(rowsOf(panel)).toContainText([
              words.stored,
              words.stored,
            ]);
          },
        );
        await panel
          .getByRole("button", { name: words.done, exact: true })
          .click();
        await expect(documentRows(page)).toHaveCount(2);
      });

      await test.step("the original comes back with the same hash", async () => {
        const saved = await savedBytes(page, () =>
          chooseAction(page, "TEST-Geht", words.download),
        );
        expect(saved.name).toBe("TEST-Geht.pdf");
        expect(hashOf(saved.content)).toBe(hashOf(CONTENT));
      });

      await test.step("one document is deleted, and the service has it no more", async () => {
        const dialog = await askToDelete(page, "TEST-Geht", words.title);
        await dialog
          .getByRole("button", { name: words.remove, exact: true })
          .click();
        await expect(dialog).toHaveCount(0);
        await page.reload();
        await expect(documentRows(page)).toHaveText([/^TEST-Bleibt\D/]);
      });

      await test.step("the user locks the vault, and the page has no document any more", async () => {
        await lock(page, words);
        await expectNowhere(page, "TEST-Bleibt");
      });

      await test.step("the vault code opens it again, and the other document is as before", async () => {
        await unlock(page, words, vaultCode, "/documents");
        await expect(documentRows(page)).toHaveText([/^TEST-Bleibt\D/]);
        const saved = await savedBytes(page, () =>
          chooseAction(page, "TEST-Bleibt", words.download),
        );
        expect(hashOf(saved.content)).toBe(hashOf(STAYS));
      });

      await test.step("the export has this document and not the deleted one, and another program opens it", async () => {
        for (const name of [words.settings, "Export"]) {
          await page.getByRole("link", { name, exact: true }).first().click();
        }
        await makeList(page, vaultCode, language);
        const part = await load(page, partName(1, language));
        expect(part.suggestedFilename()).toBe("export-1.zip");
        const original = "originals/00001_TEST-Bleibt.pdf";
        const names = await namesIn(part);
        expect(names.filter((name) => name.startsWith("originals/"))).toEqual([
          original,
        ]);
        const content = await textIn(part, original, "latin1");
        expect(hashOf(content)).toBe(hashOf(STAYS));
      });
    },
  );
}
