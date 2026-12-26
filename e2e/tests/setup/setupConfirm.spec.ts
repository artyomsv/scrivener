import { expect, test } from "../../fixtures/vaultCode.ts";
import {
  confirmNewKey,
  KEY_CALLS,
  keySheet,
  openVault,
  press,
  turnOnSetup,
  VaultPaths,
} from "./setup.ts";

const SHOW = "Show my recovery key";
const NEW_METHOD = "POST /api/vault/methods";

// D-FRESH-CHECK (part 08, section 14.2), with the first action that needs it. The tests of the component
// page have its look and axe.

test(
  "the end of a saved key needs the vault code again",
  { tag: ["@pr", "@no-repeat", "@FR-18"] },
  async ({ page, vaultCode }) => {
    const paths = new VaultPaths();
    paths.save("ACTIVE");
    await paths.start(page);
    await turnOnSetup(page);
    await page.goto("/setup");
    await openVault(page);
    await press(page, SHOW);
    await expect(keySheet(page)).toBeVisible();
    await page.reload();
    await openVault(page);
    const show = page.getByRole("button", { name: SHOW });
    await expect(show).toBeVisible();
    paths.calls.length = 0;

    const dialog = page.getByRole("dialog", { name: /^Confirm/ });
    await show.focus();
    await page.keyboard.press("Enter");
    await expect(dialog.getByRole("heading")).toBeFocused();
    await expect(dialog).toContainText("You want to make a new recovery key.");
    await page.keyboard.press("Escape");
    await expect(dialog).toHaveCount(0);
    await expect(show).toBeFocused();
    expect(paths.calls).toEqual([]);

    await page.keyboard.press("Enter");
    paths.refuseOnce({ code: "unlock_failed", status: 422 });
    await confirmNewKey(page);
    await expect(dialog).toContainText("This key does not open your vault.");
    const field = dialog.getByLabel("Vault code", { exact: true });
    await expect(field).toBeFocused();
    await expect(field).toHaveValue("");
    expect(paths.calls).toEqual(KEY_CALLS);

    paths.calls.length = 0;
    await confirmNewKey(page);
    await vaultCode.readSheet(keySheet(page));
    // The check, the new key, and the check that saves it.
    expect(paths.calls).toEqual([...KEY_CALLS, NEW_METHOD, ...KEY_CALLS]);
  },
);
