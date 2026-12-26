import { expect, test } from "../../fixtures/vaultCode.ts";
import {
  KEY_CALLS,
  turnOnPages,
  VaultPaths,
} from "../../fixtures/vaultPaths.ts";
import { newCodeField, press, showCode } from "../setup/setup.ts";
import {
  codeField,
  enterTestCode,
  openKeyFields,
  openUnlock,
} from "./unlock.ts";

const ID = "00000000-0000-4000-8000-000000000000";
const TAGS = { tag: ["@pr", "@no-repeat", "@FR-02", "@NFR-67"] };

test(
  "T-VCO-12 the unlock keeps the code nowhere, also after an error, and opens the wanted page",
  TAGS,
  async ({ page, vaultCode }) => {
    const paths = new VaultPaths();
    await paths.start(page);
    await turnOnPages(page);
    await page.goto("/setup");
    await showCode(page);
    // Also proves that the search finds the code where it is.
    await vaultCode.readFrom(newCodeField(page));

    paths.lock();
    await page.goto(`/documents/${ID}`);
    await expect(page).toHaveURL(/\/unlock$/);
    await expect(codeField(page)).toBeFocused();
    const before = paths.calls.length;

    await vaultCode.enter(codeField(page), "password app");
    expect(await vaultCode.places()).toEqual(["field"]);
    paths.refuseOnce({ code: "unlock_failed", status: 422 });
    await press(page, "Unlock");
    await expect(page.getByRole("main")).toContainText(
      "This key does not open your vault.",
    );
    await expect(codeField(page)).toBeFocused();
    expect(await vaultCode.places()).toEqual([]);

    await vaultCode.enter(codeField(page), "paste");
    const goOn = paths.hold();
    await codeField(page).press("Enter");
    await expect(
      page.getByRole("button", { name: "Opening the vault..." }),
    ).toBeVisible();
    expect(await vaultCode.places()).toEqual([]);
    goOn();
    await expect(page).toHaveURL(new RegExp(`/documents/${ID}$`));
    expect(await vaultCode.places()).toEqual([]);
    expect(paths.calls.slice(before)).toEqual([...KEY_CALLS, ...KEY_CALLS]);
  },
);

test(
  "T-VCO-12 the 9 fields of the unlock page keep a key nowhere, also after an error",
  TAGS,
  async ({ page, vaultCode }) => {
    const paths = new VaultPaths();
    await paths.start(page);
    await turnOnPages(page);
    await page.goto("/setup");
    await showCode(page);
    // An unlock takes both kinds in these fields, and this page knows only a vault code.
    await vaultCode.readFrom(newCodeField(page));
    paths.lock();
    await page.goto("/unlock");
    const fields = await openKeyFields(page);
    const before = paths.calls.length;

    await vaultCode.enterKey(fields, "typing");
    expect(await vaultCode.places()).toEqual(["field"]);
    paths.refuseOnce({ code: "unlock_failed", status: 422 });
    await press(page, "Unlock with the recovery key");
    await expect(page.getByRole("main")).toContainText(
      "Is it an older code? Use the newest one, or the recovery key.",
    );
    await expect(fields.first()).toBeFocused();
    expect(await vaultCode.places()).toEqual([]);

    await vaultCode.enterKey(fields, "paste");
    await fields.last().press("Enter");
    await expect(page).toHaveURL((url) => url.pathname === "/");
    expect(await vaultCode.places()).toEqual([]);
    expect(paths.calls.slice(before)).toEqual([...KEY_CALLS, ...KEY_CALLS]);
  },
);

test(
  "the unlock ignores a foreign return path, and a second tab goes on by itself",
  TAGS,
  async ({ page }) => {
    await openUnlock(page);
    const second = await page.context().newPage();
    await second.goto("/unlock");
    await expect(codeField(second)).toBeFocused();
    await page.evaluate(() => {
      // A browser reads the second character as a slash, so this is another server.
      sessionStorage.setItem("docvault.return", "/\\canary.invalid/documents");
    });
    await enterTestCode(codeField(page));
    await expect(page).toHaveURL((url) => url.pathname === "/");
    await expect(second).toHaveURL((url) => url.pathname === "/");
    expect(new URL(page.url()).origin).toBe(new URL(second.url()).origin);
    expect(await page.evaluate(() => sessionStorage.length)).toBe(0);
  },
);
