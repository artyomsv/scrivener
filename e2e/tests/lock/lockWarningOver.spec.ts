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
import { comeBack, OpenVault, warning } from "./lock.ts";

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

test("TEST focus log", TAGS, async ({ page }) => {
  test.setTimeout(90_000);
  await page.addInitScript(() => {
    const log: string[] = [];
    Object.assign(window, { testLog: log });
    const name = (at: EventTarget | null) =>
      at instanceof HTMLElement
        ? `${at.tagName}:${(at.textContent || at.getAttribute("name") || "").slice(0, 25)}`
        : String(at);
    const add = (what: string) =>
      log.push(
        `${performance.now().toFixed(1)} ${what} [${name(document.activeElement)}]`,
      );
    for (const kind of ["focusin", "focusout", "keydown", "visibilitychange"])
      document.addEventListener(
        kind,
        (event) => add(`${kind} ${name(event.target)}`),
        true,
      );
    const real = HTMLElement.prototype.focus;
    HTMLElement.prototype.focus = function (options) {
      add(
        `focus() ${name(this)} by ${(new Error().stack ?? "")
          .split("\n")
          .slice(2, 7)
          .map((line) => line.replace(/https:.*\/assets\//, ""))
          .join(" < ")}`,
      );
      real.call(this, options);
    };
    let was = "";
    const frame = () => {
      const now =
        String(
          document.body.innerHTML.match(/role="alertdialog"/g)?.length ?? 0,
        ) + name(document.activeElement);
      if (now !== was) add(`frame dialogs ${now}`);
      was = now;
      requestAnimationFrame(frame);
    };
    window.addEventListener("load", frame);
  });
  const { vault } = await openList(page);
  const panel = await openRename(page, NAME);
  const field = panel.getByRole("textbox", { name: /^Name/ });
  await field.fill("TEST-typed");
  for (let round = 0; round < 14; round += 1) {
    const active = () =>
      page.evaluate(() =>
        `${document.activeElement?.tagName ?? ""}:${document.activeElement?.textContent ?? ""}`.slice(
          0,
          60,
        ),
      );
    if (round > 5 || round === 0) await new Promise((resolve) => setTimeout(resolve, 1000));
    await warn(page, vault);
    const first = await active();
    await page.keyboard.press("Escape");
    await warn(page, vault);
    await new Promise((resolve) => setTimeout(resolve, 400));
    const second = await active();
    await page.keyboard.press("Escape");
    await new Promise((resolve) => setTimeout(resolve, 500));
    const log = [
      first,
      second,
      ...(await page.evaluate(() =>
        (window as unknown as { testLog: string[] }).testLog.splice(0),
      )),
    ];
    if (
      !first.startsWith("H2") ||
      !second.startsWith("H2") ||
      (await warning(page).count()) > 0
    )
      console.log(`FOCUS round ${String(round)} first ${first} second ${second} ${round < 2 || !second.startsWith("H2") ? log.join("\n") : ""}`);
    await expect(field).toBeFocused();
  }
});
