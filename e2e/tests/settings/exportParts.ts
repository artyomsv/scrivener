import { execFile } from "node:child_process";
import { promisify } from "node:util";
import type { Download, Page } from "@playwright/test";
import { expect } from "../../fixtures/listeners.ts";
import type { VaultCode } from "../../fixtures/vaultCode.ts";
import {
  chooseFiles,
  openDocuments,
  rowsOf,
  type TestFile,
  withFilesOnDisk,
} from "../documents/documents.ts";
import {
  checkDialog,
  expectWarning,
  type Language,
  openExport,
  partButton,
  prepareButton,
} from "./export.ts";

// The steps of a person with the real service, and the ZIP as another program reads it.

const run = promisify(execFile);

/** The first bytes are enough for the service. */
export function file(name: string, length: number): TestFile {
  const start = `%PDF-1.4 ${name} `;
  return { name: `${name}.pdf`, content: start.padEnd(length, "0123456789") };
}

export async function upload(
  page: Page,
  files: readonly TestFile[],
): Promise<void> {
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

export async function prepare(page: Page, vaultCode: VaultCode): Promise<void> {
  await openExport(page);
  await makeList(page, vaultCode);
}

/** From the page with the warning to the list of parts. */
export async function makeList(
  page: Page,
  vaultCode: VaultCode,
  language: Language = "en",
): Promise<void> {
  await expectWarning(page, language);
  await prepareButton(page, language).click();
  const { field, confirm } = checkDialog(page, language);
  // The first code of this person. The newest one is the recovery key.
  await vaultCode.enter(field, "password app", 0);
  await confirm.click();
  await expect(partButton(page, 1, language)).toBeVisible();
}

export async function load(page: Page, button: string): Promise<Download> {
  const waiting = page.waitForEvent("download");
  await page.getByRole("button", { name: button, exact: true }).click();
  return waiting;
}

/** The names in the ZIP, as another program reads them. It is red for a ZIP that is not whole. */
export async function namesIn(download: Download): Promise<string[]> {
  expect(await download.failure()).toBeNull();
  const place = await download.path();
  await run("unzip", ["-tqq", place]);
  return (await run("unzip", ["-Z1", place])).stdout.trim().split("\n");
}

export async function textIn(
  download: Download,
  name: string,
  encoding: BufferEncoding = "utf8",
): Promise<string> {
  const place = await download.path();
  return (await run("unzip", ["-p", place, name], { encoding })).stdout;
}
