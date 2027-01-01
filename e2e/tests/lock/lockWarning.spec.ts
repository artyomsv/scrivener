import path from "node:path";
import type { Page } from "@playwright/test";
import { axeFaults } from "../../fixtures/axe.ts";
import { expect, test } from "../../fixtures/listeners.ts";
import { takePicture } from "../../fixtures/picture.ts";
import { compareWithReference } from "../../fixtures/reference.ts";
import { isTooWide } from "../../fixtures/width.ts";
import { comeBack, openDocument, OpenVault, warning } from "./lock.ts";

// D-LOCK-WARNING before the end of the idle time (part 08, section 14.1). The clock is the real one: the
// service gives an end that is near. lockWarningEnd.spec.ts has the end of the total time.

const PICTURES = path.join(import.meta.dirname, "../../test-results/pictures");
// A trace would hold the program of axe.
test.use({ trace: "off" });

const TAGS = { tag: ["@pr", "@no-repeat", "@FR-06"] };

async function openWith(page: Page, idleSeconds: number): Promise<OpenVault> {
  const vault = new OpenVault();
  vault.locksAtEnd = true;
  vault.endIn(idleSeconds);
  await vault.start(page);
  await openDocument(page);
  return vault;
}

test(
  "T-A11-06 T-REF-01 the warning is read aloud, and one key makes the time longer",
  TAGS,
  async ({ page }) => {
    const vault = await openWith(page, 115);
    const dialog = warning(page);
    await expect(dialog).toContainText(
      /It locks at \d\d:\d\d, in 2 minutes, because nothing was done\./,
    );
    await expect(dialog.getByRole("heading")).toBeFocused();
    // A screen reader reads these words when the dialog opens.
    await expect(dialog).toHaveAccessibleDescription(/^It locks at /);
    expect(
      await compareWithReference(page, "lock-warning", "dialog"),
    ).toHaveLength(2);
    expect(await axeFaults(page)).toEqual([]);
    // The reference has no picture for dark.
    await page.setViewportSize({ width: 1280, height: 900 });
    await page.emulateMedia({ colorScheme: "dark" });
    await takePicture(page, { path: `${PICTURES}/lock-warning-dark.png` });
    expect(await axeFaults(page)).toEqual([]);
    await page.emulateMedia({ colorScheme: "light" });
    await page.setViewportSize({ width: 320, height: 568 });
    expect(await isTooWide(page)).toBe(false);
    await takePicture(page, { path: `${PICTURES}/lock-warning-320.png` });

    // The two keys are no activity by themselves: only the button calls the service.
    await page.keyboard.press("Tab");
    const stay = dialog.getByRole("button", { name: "Stay open" });
    await expect(stay).toBeFocused();
    expect(vault.activities).toBe(0);
    await page.keyboard.press("Enter");
    await expect(dialog).toHaveCount(0);
    expect(vault.activities).toBe(1);
  },
);

test(
  "T-A11-06 after Stay open the vault is open for longer than the old end",
  TAGS,
  async ({ page }) => {
    const vault = await openWith(page, 14);
    const oldEnd = Date.parse(vault.idleEnd ?? "");
    // The service moves the end only for a call with the header of a click. Without it, it locks at the old one.
    const asked = page.waitForResponse("**/api/vault/activity");
    await warning(page).getByRole("button", { name: "Stay open" }).click();
    expect((await asked).status()).toBe(200);
    expect(vault.activities).toBe(1);
    await expect(warning(page)).toHaveCount(0);
    await expect
      .poll(() => Date.now() - oldEnd, { timeout: 20_000 })
      .toBeGreaterThan(2_000);
    await comeBack(page);
    await expect(page.getByRole("banner")).toContainText(
      "Locks in 15 minutes if you do nothing",
    );
    await expect(
      page.getByRole("heading", { level: 1, name: "Document" }),
    ).toBeVisible();
    await expect(page.getByRole("alertdialog")).toHaveCount(0);
    // Nothing else has moved the end.
    expect(vault.activities).toBe(1);
  },
);

test(
  "T-A11-06 Escape changes no time, and at 1 minute the warning comes again",
  TAGS,
  async ({ page }) => {
    const vault = await openWith(page, 72);
    const dialog = warning(page);
    await expect(dialog).toContainText("in 2 minutes");
    await page.keyboard.press("Escape");
    await expect(dialog).toHaveCount(0);
    await expect(dialog).toContainText("in 1 minute,", { timeout: 15_000 });
    expect(vault.activities).toBe(0);
    vault.isActivityBroken = true;
    await dialog.getByRole("button", { name: "Stay open" }).click();
    await expect(dialog).toContainText("The server did not answer.");
    await expect(page.getByRole("alert")).toContainText(
      "The server did not answer.",
    );
    await page.keyboard.press("Escape");
    await expect(dialog).toHaveCount(0);
    // The next key is a normal action again.
    vault.isActivityBroken = false;
    await page.keyboard.press("Shift");
    await expect.poll(() => vault.activities).toBe(2);
    await expect(page.getByRole("banner")).toContainText(/Locks in 15 minutes/);
  },
);

test(
  "T-A11-06 after a lost answer, Stay open says until when the vault can stay open",
  TAGS,
  async ({ page }) => {
    const vault = await openWith(page, 115);
    const oldEnd = vault.idleEnd;
    const dialog = warning(page);
    await expect(dialog).toBeVisible();
    // The service moves the end, and then the connection is gone.
    vault.isAway = true;
    await dialog.getByRole("button", { name: "Stay open" }).click();
    await expect(dialog).toContainText("The server did not answer.");
    expect(vault.activities).toBe(1);
    expect(vault.idleEnd).not.toBe(oldEnd);
    const words = /can stay open until (\d\d:\d\d)\. Try again\./;
    await expect(dialog).toContainText(words);
    const shown = words.exec((await dialog.textContent()) ?? "")?.[1];
    // The page counts from the moment of the fault, a little after the service. But it knows the time of the
    // service only in full seconds, so its clock can also be up to 1 second late.
    const possible = await page.evaluate(
      (end) =>
        [-1_000, 0, 10_000].map((later) =>
          new Date(end + later).toLocaleTimeString("en-GB", {
            hour: "2-digit",
            minute: "2-digit",
          }),
        ),
      Date.parse(vault.idleEnd ?? ""),
    );
    expect(possible).toContain(shown);
    await page.setViewportSize({ width: 320, height: 568 });
    expect(await isTooWide(page)).toBe(false);
    await takePicture(page, { path: `${PICTURES}/lock-warning-lost-320.png` });

    vault.isAway = false;
    await comeBack(page);
    await expect(dialog).toHaveCount(0);
    await expect(page.getByRole("banner")).toContainText(/Open, 15 min/);
    expect(vault.activities).toBe(1);
  },
);

test(
  "a key in another tab makes the time longer and closes the warning here",
  TAGS,
  async ({ page }) => {
    const vault = await openWith(page, 115);
    const other = await page.context().newPage();
    await openDocument(other);
    for (const tab of [page, other]) await expect(warning(tab)).toBeVisible();
    await other.keyboard.press("Escape");
    await expect(warning(other)).toHaveCount(0);
    await expect(warning(page)).toBeVisible();
    expect(vault.activities).toBe(0);
    await other.keyboard.press("Shift");
    await expect.poll(() => vault.activities).toBe(1);
    await comeBack(page);
    await expect(warning(page)).toHaveCount(0);
  },
);

test(
  "without an action the page locks at the end, also below the warning",
  TAGS,
  async ({ page }) => {
    const vault = await openWith(page, 9);
    await expect(warning(page)).toBeVisible();
    await page.keyboard.press("a");
    await expect(page).toHaveURL(/\/unlock$/, { timeout: 20_000 });
    await expect(page.getByRole("alertdialog")).toHaveCount(0);
    expect(vault.activities).toBe(0);
  },
);
