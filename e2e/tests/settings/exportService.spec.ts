import { execFile } from "node:child_process";
import { promisify } from "node:util";
import type { Download, Page } from "@playwright/test";
import { expect, test } from "../../fixtures/exportService.ts";
import { breakNewestFile } from "../../fixtures/storedFile.ts";
import type { VaultCode } from "../../fixtures/vaultCode.ts";
import {
  chooseFiles,
  openDocuments,
  rowsOf,
  type TestFile,
  withFilesOnDisk,
} from "../documents/documents.ts";
import { makeVault } from "../documents/newVault.ts";
import { openExport, partButton, prepareButton } from "./export.ts";

// P26 with the real service and real downloads of the browser. The flag is on only for the tests of this file.

const TAGS = { tag: ["@serial", "@FR-09", "@FR-06"] };
const LARGE = 4_000_000;

const run = promisify(execFile);

/** The first bytes are enough for the service. */
function file(name: string, length: number): TestFile {
  const start = `%PDF-1.4 ${name} `;
  return { name: `${name}.pdf`, content: start.padEnd(length, "0123456789") };
}

async function upload(page: Page, files: readonly TestFile[]): Promise<void> {
  await openDocuments(page);
  const panel = page.getByRole("complementary");
  await withFilesOnDisk(files, async (places) => {
    await chooseFiles(page, page.getByRole("main"), places);
    await expect(rowsOf(panel)).toHaveCount(files.length);
    for (const row of await rowsOf(panel).all()) {
      await expect(row).toContainText("Stored. Not read yet");
    }
  });
}

async function prepare(page: Page, vaultCode: VaultCode): Promise<void> {
  await openExport(page);
  await expect(page.getByRole("main")).toContainText(
    "The files are not encrypted.",
  );
  await prepareButton(page).click();
  const dialog = page.getByRole("dialog");
  // The first code of this person. The newest one is the recovery key.
  await vaultCode.enter(
    dialog.getByLabel("Vault code", { exact: true }),
    "password app",
    0,
  );
  await dialog.getByRole("button", { name: "Confirm", exact: true }).click();
  await expect(partButton(page, 1)).toBeVisible();
}

async function load(page: Page, button: string): Promise<Download> {
  const waiting = page.waitForEvent("download");
  await page.getByRole("button", { name: button, exact: true }).click();
  return waiting;
}

/** The names in the ZIP, as another program reads them. It is red for a ZIP that is not whole. */
async function namesIn(download: Download): Promise<string[]> {
  expect(await download.failure()).toBeNull();
  const place = await download.path();
  await run("unzip", ["-tqq", place]);
  return (await run("unzip", ["-Z1", place])).stdout.trim().split("\n");
}

async function textIn(download: Download, name: string): Promise<string> {
  return (await run("unzip", ["-p", await download.path(), name])).stdout;
}

test(
  "T-UIX-10 a part is a file with the originals, and after a lock the next one waits for the unlock",
  TAGS,
  async ({ page, makeUser, vaultCode }) => {
    await makeVault(page, await makeUser("is set up"), vaultCode);
    const main = page.getByRole("main");
    await upload(page, [file("TEST-one", 3000), file("TEST-two", 3000)]);
    await prepare(page, vaultCode);
    await expect(main).toContainText(/2 parts, \d+ kB together/);

    const first = await load(page, "Download: part 1");
    expect(first.suggestedFilename()).toBe("export-1.zip");
    const names = await namesIn(first);
    const original = names.find((name) => name.startsWith("originals/"));
    expect(original).toMatch(/^originals\/00001_TEST-(one|two)\.pdf$/);
    expect(names).toContain("SHA256SUMS");
    expect(names).not.toContain("missing.csv");
    // The page names these numbers.
    await expect(main).toContainText(
      '"Uploads without an original" and "Entries that do not open" must be 0',
    );
    const readme = await textIn(first, "README.txt");
    expect(readme).toMatch(/^Uploads without an original: +0\r?$/m);
    expect(readme).toMatch(/^Entries that do not open: +0\r?$/m);
    // The key of this vault, by its kind.
    expect(await textIn(first, "data/vault.json")).toContain('"VAULT_CODE"');
    expect(await textIn(first, "data/vault.csv")).toContain("Key: vault code");
    expect(await textIn(first, original ?? "")).toMatch(/^%PDF-1\.4 TEST-/);
    await expect(main).toContainText(/Started at \d\d:\d\d/);
    await expect(main).not.toContainText("Runs now");

    const id = /exports\/([^/]+)\/parts/.exec(first.url())?.[1] ?? "";
    expect(id).toMatch(/^[\da-f-]{36}$/);
    const kept = await page.evaluate(() =>
      JSON.stringify([
        document.title,
        window.location.href,
        history.state,
        Object.entries(localStorage),
        Object.entries(sessionStorage),
        document.cookie,
      ]),
    );
    expect(kept).not.toContain(id);

    await page.getByRole("button", { name: "Lock now" }).first().click();
    await expect(main).toContainText("You have a list of parts of an export.");
    await expect(partButton(page, 2)).toHaveCount(0);
    const path = `/api/exports/${id}/parts/2`;
    await expect
      .poll(async () => (await page.request.get(path)).status())
      .toBe(423);

    await vaultCode.enter(
      page.getByLabel("Vault code", { exact: true }),
      "password app",
      0,
    );
    await page.getByRole("button", { name: "Unlock", exact: true }).click();
    // The same list, without a new check.
    const second = await load(page, "Download: part 2");
    expect(second.suggestedFilename()).toBe("export-2.zip");
    expect((await namesIn(second)).join()).toMatch(/originals\/00002_TEST-/);
  },
);

test(
  "T-UIX-10 a part that is cut is a failed download, and the next try names the broken file",
  TAGS,
  async ({ page, makeUser, vaultCode }) => {
    await makeVault(page, await makeUser("is set up"), vaultCode);
    await upload(page, [file("TEST-large", LARGE)]);
    await breakNewestFile(LARGE);
    await prepare(page, vaultCode);
    const main = page.getByRole("main");

    const cut = await load(page, "Download: part 1");
    expect(cut.suggestedFilename()).toBe("export-1.zip");
    expect(await cut.failure()).not.toBeNull();
    // The page does not know it, so it says only what it knows.
    await expect(main).toContainText(/Started at \d\d:\d\d/);
    await expect(main).toContainText(
      "If your browser shows a failed download, or if a ZIP file does not open, download this part again.",
    );

    const again = await load(page, "Download again: part 1");
    expect(await namesIn(again)).toContain("missing.csv");
    expect(await textIn(again, "missing.csv")).toContain("file_damaged");
    expect(await textIn(again, "README.txt")).toMatch(
      /^Uploads without an original: +1\r?$/m,
    );
  },
);
