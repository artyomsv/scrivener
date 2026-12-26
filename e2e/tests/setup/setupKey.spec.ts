import type { Page } from "@playwright/test";
import { expect, test } from "../../fixtures/vaultCode.ts";
import {
  KEY_CALLS,
  keySheet,
  openVault,
  press,
  stepHeading,
  turnOnSetup,
  VaultPaths,
} from "./setup.ts";

const CONTINUE = "Continue with your set-up";
const KEY_FOR = "Your recovery key opens the vault if the code is lost";
const SHOW = "Show my recovery key";
const DONE = "I have the key on paper";
const TAGS = { tag: ["@pr", "@no-repeat", "@FR-02", "@NFR-67"] };
/** 35 mm for the squares alone, and 4 of 37 parts are empty on each side. */
const MIN_CODE_PIXELS = ((35 * 37) / 29) * (96 / 25.4);

async function openKeyStep(page: Page): Promise<VaultPaths> {
  const paths = new VaultPaths();
  paths.save("ACTIVE");
  await paths.start(page);
  await turnOnSetup(page);
  await page.goto("/setup");
  await expect(stepHeading(page, CONTINUE)).toBeVisible();
  await openVault(page);
  await expect(stepHeading(page, KEY_FOR)).toBeFocused();
  return paths;
}

function qrCode(page: Page) {
  return page.getByRole("img", { name: "QR code of the recovery key" });
}

// True or false, because the message of a red "expect" would hold the key.
function hasFacts(page: Page, facts: string): Promise<boolean> {
  return keySheet(page).evaluate(
    (sheet: HTMLElement, wanted) => sheet.innerText.includes(wanted),
    facts,
  );
}

function printsOnlySheet(page: Page): Promise<boolean> {
  return keySheet(page).evaluate(
    (sheet: HTMLElement) =>
      sheet.innerText.length > 0 &&
      document.body.innerText.trim() === sheet.innerText.trim(),
  );
}

test(
  "T-VCO-12 the recovery key is only on its sheet, and the page keeps it nowhere",
  TAGS,
  async ({ page, vaultCode }) => {
    const paths = await openKeyStep(page);
    await expect(keySheet(page)).toHaveCount(0);
    expect(paths.calls).toEqual(KEY_CALLS);

    await press(page, SHOW);
    await expect(stepHeading(page, "Print this key now")).toBeFocused();
    await vaultCode.readSheet(keySheet(page));
    expect(paths.recoveryKey).toBe("ENROLLED");
    expect(paths.calls.slice(2)).toEqual([
      "POST /api/vault/methods",
      ...KEY_CALLS,
    ]);
    expect(await vaultCode.places()).toEqual([]);
    expect(await hasFacts(page, "Key no. 1, 01.01.1970")).toBe(true);
    await expect(page).toHaveTitle("Recovery key");
    await expect(
      page.getByRole("button", { name: /copy|download/i }),
    ).toHaveCount(0);

    await press(page, DONE);
    await expect(
      stepHeading(page, "Type the key from the paper"),
    ).toBeFocused();
    expect(await vaultCode.isShown()).toBe(false);
    expect(await vaultCode.places()).toEqual([]);
    await expect(page).not.toHaveTitle("Recovery key");
  },
);

test(
  "the paper has only the sheet on one page, black on white, also from a dark phone",
  TAGS,
  async ({ page, vaultCode, browserName }) => {
    await openKeyStep(page);
    await press(page, SHOW);
    await vaultCode.readSheet(keySheet(page));
    // A search that finds nothing must first see the rest of the page.
    expect(await printsOnlySheet(page)).toBe(false);

    for (const width of [1280, 390]) {
      await page.setViewportSize({ width, height: 800 });
      await page.emulateMedia({ media: "print", colorScheme: "dark" });
      expect(await printsOnlySheet(page)).toBe(true);
      await expect(keySheet(page)).toHaveCSS("color", "rgb(0, 0, 0)");
      await expect(keySheet(page)).toHaveCSS(
        "background-color",
        "rgb(255, 255, 255)",
      );
      const code = await qrCode(page).boundingBox();
      expect(code?.width).toBeGreaterThanOrEqual(MIN_CODE_PIXELS);
      await page.emulateMedia({ media: "screen" });
    }
    if (browserName === "chromium") {
      // Only in the memory of the test.
      const file = (await page.pdf({ format: "A4" })).toString("latin1");
      expect(file.match(/\/Type\s*\/Page\b/g)).toHaveLength(1);
    }
  },
);

test(
  "a phone hides the QR code until the person asks for it",
  TAGS,
  async ({ page, vaultCode }) => {
    await page.setViewportSize({ width: 390, height: 800 });
    await openKeyStep(page);
    await press(page, SHOW);
    await vaultCode.readSheet(keySheet(page));
    await expect(qrCode(page)).toHaveCount(0);
    await page.getByRole("main").getByRole("group").click();
    await expect(qrCode(page)).toBeInViewport();
    await press(page, DONE);
  },
);

test(
  "a key that was shown is gone after a reload, and the next one replaces it",
  TAGS,
  async ({ page, vaultCode }) => {
    const paths = await openKeyStep(page);
    await press(page, SHOW);
    await vaultCode.readSheet(keySheet(page));
    await page.reload();
    await expect(stepHeading(page, CONTINUE)).toBeVisible();
    expect(await vaultCode.isShown()).toBe(false);

    await openVault(page);
    await press(page, SHOW);
    await vaultCode.readSheet(keySheet(page));
    // After the reload the page does not know the number of the first paper.
    expect(await hasFacts(page, "01.01.1970")).toBe(true);
    expect(await hasFacts(page, "Key no.")).toBe(false);
    await expect(page.getByRole("main")).toContainText(
      "An older paper with a recovery key does not work any more. Destroy it.",
    );
    await page.getByRole("link", { name: "Privacy", exact: true }).click();
    await expect(page).toHaveURL(/\/privacy$/);
    await page.goBack();
    await expect(stepHeading(page, CONTINUE)).toBeVisible();
    expect(await vaultCode.isShown()).toBe(false);

    await openVault(page);
    await expect(stepHeading(page, KEY_FOR)).toBeFocused();
    paths.refuseOnce({ code: "vault_locked", status: 423 });
    await press(page, SHOW);
    await expect(stepHeading(page, CONTINUE)).toBeFocused();
    await expect(page.getByRole("main")).toContainText(
      "Your session ended for safety.",
    );
    await expect(page).toHaveURL(/\/setup$/);
    expect(await vaultCode.places()).toEqual([]);
  },
);
