import type { Locator, Page } from "@playwright/test";
import { axeFaults } from "../../fixtures/axe.ts";
import { expect, test } from "../../fixtures/listeners.ts";
import { compareWithReference } from "../../fixtures/reference.ts";
import { KEY_CALLS, VaultPaths } from "../../fixtures/vaultPaths.ts";
import { askToDelete, openRename } from "../documents/documentList.ts";
import {
  chooseFiles,
  openDocuments,
  openPanel,
  pdf,
  rowsOf,
  UploadService,
} from "../documents/documents.ts";
import { codeField, enterTestCode } from "../unlock/unlock.ts";
import { comeBack, expectNowhere, OpenVault, warning } from "./lock.ts";

// The box of the open vault on P05, and the lock warning above a form, a dialog and the upload panel
// (part 08, sections 6.4 and 14.1).

// A trace would hold the program of axe.
test.use({ trace: "off" });

const TAGS = { tag: ["@pr", "@no-repeat", "@FR-06"] };
const NAME = "TEST-Brief";
const FILE = "TEST-file.pdf";
const UNSAVED = "Unsaved input on this page will be lost.";

interface Both {
  service: UploadService;
  vault: OpenVault;
}

/** The documents come from "service", and all about the vault from "vault". */
async function openList(page: Page, minutes?: number): Promise<Both> {
  const service = new UploadService();
  await service.start(page);
  const vault = new OpenVault();
  vault.facts = { loginMark: service.loginMark };
  if (minutes !== undefined) vault.endIn(minutes * 60);
  await vault.start(page);
  await openDocuments(page);
  return { service, vault };
}

/** The page hears of an end that is near. */
async function warn(
  page: Page,
  vault: OpenVault,
  totalSeconds?: number,
): Promise<void> {
  // The call for the first click is over, and the next one can come only after 30 seconds.
  await expect.poll(() => vault.activities).toBeGreaterThan(0);
  vault.endIn(115, totalSeconds);
  await comeBack(page);
  const dialog = page.getByRole("alertdialog");
  await expect(dialog).toBeVisible();
  // Never on a button: the next key of a person who types would press it.
  await expect(dialog.getByRole("heading")).toBeFocused();
}

function isInert(part: Locator): Promise<boolean> {
  return part.evaluate((element) => {
    let at: Element | null = element;
    while (at !== null) {
      if (at instanceof HTMLElement && at.inert) return true;
      at = at.parentElement;
    }
    return false;
  });
}

/** Escape and "Stay open" close only the warning. What is below stays, and it has the focus again. */
async function expectAbove(
  page: Page,
  vault: OpenVault,
  below: Locator,
  focused: Locator,
): Promise<void> {
  await warn(page, vault);
  // The page stays below the warning, and nobody can reach it.
  await expect.poll(() => isInert(below)).toBe(true);
  // The warning fades in. Before the end of it, axe sees text and background in one colour.
  await page.evaluate(() =>
    Promise.all(document.getAnimations().map(({ finished }) => finished)),
  );
  expect(await axeFaults(page)).toEqual([]);
  await page.keyboard.press("Escape");
  await expect(warning(page)).toHaveCount(0);
  expect(await isInert(below)).toBe(false);
  await expect(focused).toBeFocused();

  const before = vault.activities;
  await warn(page, vault);
  await warning(page).getByRole("button", { name: "Stay open" }).click();
  await expect(warning(page)).toHaveCount(0);
  expect(vault.activities).toBe(before + 1);
  await expect(below).toBeVisible();
  await expect(focused).toBeFocused();
}

test(
  "T-REF-01 the box of the open vault says in how many minutes it locks",
  TAGS,
  async ({ page }) => {
    await openList(page, 11.9);
    await expect(page.getByRole("banner")).toContainText(
      "Locks in 12 minutes if you do nothing",
    );
    expect(
      await compareWithReference(page, "p05", "ready", "open-vault"),
    ).toEqual([
      "reference-p05-open-vault-desktop-light.png",
      "reference-p05-open-vault-desktop-dark.png",
      "reference-p05-open-vault-phone-light.png",
    ]);
  },
);

test(
  "T-A11-06 the warning opens above the form for a name, and the typed name stays",
  TAGS,
  async ({ page }) => {
    const { service, vault } = await openList(page);
    const panel = await openRename(page, NAME);
    const field = panel.getByRole("textbox", { name: /^Name/ });
    await field.fill("TEST-typed");
    await warn(page, vault);
    await expect(warning(page)).toContainText(UNSAVED);
    await page.keyboard.press("Escape");
    await expectAbove(page, vault, panel, field);
    await expect(field).toHaveValue("TEST-typed");
    await field.press("Enter");
    await expect
      .poll(() => service.list.changes)
      .toMatchObject([{ name: "TEST-typed" }]);
  },
);

test(
  "at the end, the page locks below the warning and a form, and nothing of the form is left",
  TAGS,
  async ({ page }) => {
    const { service, vault } = await openList(page);
    const panel = await openRename(page, NAME);
    await panel.getByRole("textbox", { name: /^Name/ }).fill("CANARY-typed");
    await expect.poll(() => vault.activities).toBeGreaterThan(0);
    vault.locksAtEnd = true;
    vault.endIn(9);
    await comeBack(page);
    await expect(warning(page)).toContainText(UNSAVED);
    await expect(page).toHaveURL(/\/unlock$/, { timeout: 20_000 });
    await expect(page.getByRole("alertdialog")).toHaveCount(0);
    await expect(page.getByRole("complementary")).toHaveCount(0);
    await expectNowhere(page, NAME);
    await expect(page.getByRole("textbox", { name: /^Name/ })).toHaveCount(0);
    expect(service.list.changes).toEqual([]);
  },
);

test(
  "T-A11-06 the warning opens above the question before a deletion, and nothing is deleted",
  TAGS,
  async ({ page }) => {
    const { service, vault } = await openList(page);
    const dialog = await askToDelete(page, NAME);
    await expectAbove(page, vault, dialog, dialog.getByRole("heading"));
    expect(service.list.removals).toEqual([]);
  },
);

test(
  "a file that is on its way goes on after Stay open, and goes again after a new unlock",
  TAGS,
  async ({ page }) => {
    const paths = new VaultPaths();
    paths.save("ACTIVE");
    await paths.start(page);
    const { service, vault } = await openList(page);
    await page
      .context()
      .route("**/api/vault/checks/*/unlock-key", async (route) => {
        vault.endIn(900);
        await route.fallback();
      });
    service.ways.set(FILE, "on its way");
    const panel = await openPanel(page);
    await chooseFiles(page, panel, [pdf(FILE)]);
    await expect.poll(() => service.contents).toEqual([FILE]);

    await warn(page, vault);
    // The file is not lost at a lock: it goes on after the unlock.
    await expect(warning(page)).not.toContainText(UNSAVED);
    await warning(page).getByRole("button", { name: "Stay open" }).click();
    await expect(page.getByRole("alertdialog")).toHaveCount(0);
    await expect(rowsOf(panel)).toContainText([/Sending, \d+%/]);
    expect(service.contents).toEqual([FILE]);

    // The service would refuse the file of the old session at its end, and that would lock the page.
    await warn(page, vault, 115);
    await warning(page, "Your session ends soon")
      .getByRole("button", { name: "Unlock again now", exact: true })
      .click();
    service.ways.delete(FILE);
    await enterTestCode(codeField(page));
    await expect(page.getByRole("alertdialog")).toHaveCount(0);
    await expect.poll(() => service.contents).toEqual([FILE, FILE]);
    await expect(rowsOf(panel)).toContainText([/Stored\. Not read yet/]);
    expect(service.announced).toEqual([FILE]);
    expect(paths.calls).toEqual(KEY_CALLS);
    await expect(page).toHaveURL(/\/documents$/);
  },
);
