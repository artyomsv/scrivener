import type { Page } from "@playwright/test";
import { expect, test } from "../../fixtures/vaultCode.ts";
import {
  KEY_CALLS,
  newCodeField,
  press,
  showCode,
  stepHeading,
  turnOnSetup,
  VaultPaths,
} from "./setup.ts";

const ENTER = "Enter the code that you saved";
const TAGS = { tag: ["@pr", "@no-repeat", "@FR-17"] };
/** V10 of part 01, section 21.2: a valid code, but not the one of this vault. */
const OTHER_CODE = "000G-40R4-0M30-E209-185G-R38E-1W81-24GK-FVAM";

function field(page: Page) {
  return page.getByLabel("Vault code", { exact: true });
}

test(
  "T-VCO-05 only the saved code passes, from an empty field, and it stays nowhere",
  TAGS,
  async ({ page, vaultCode }) => {
    const paths = new VaultPaths();
    await paths.start(page);
    await turnOnSetup(page);
    await page.goto("/setup");
    await showCode(page);
    await vaultCode.readFrom(newCodeField(page));
    await press(page, "I have saved the code");
    await expect(stepHeading(page, ENTER)).toBeFocused();
    await expect(field(page)).toHaveValue("");
    expect(await vaultCode.places()).toEqual([]);
    expect(paths.method).toBe("ENROLLED");

    await field(page).fill(OTHER_CODE);
    await field(page).press("Enter");
    await expect(page.getByRole("main")).toContainText(
      "The code did not open the vault.",
    );
    expect(paths.method).toBe("ENROLLED");
    await expect(field(page)).toBeFocused();

    // The step goes on after a reload, because the code is saved.
    await page.reload();
    await expect(stepHeading(page, ENTER)).toBeVisible();
    await vaultCode.enter(field(page), "paste");
    expect(await vaultCode.places()).toEqual(["field"]);
    await press(page, "Check the code");
    await expect(stepHeading(page, "Recovery key")).toBeFocused();
    expect(paths.method).toBe("ACTIVE");
    expect(await vaultCode.places()).toEqual([]);
    expect(paths.calls.slice(2)).toEqual([
      ...KEY_CALLS,
      ...KEY_CALLS,
      ...KEY_CALLS,
    ]);
  },
);

test(
  "a code that was not saved is replaced by a new one, and a closed vault starts again",
  TAGS,
  async ({ page, vaultCode }) => {
    const paths = new VaultPaths();
    await paths.start(page);
    await turnOnSetup(page);
    await page.goto("/setup");
    await showCode(page);
    await vaultCode.readFrom(newCodeField(page));
    await press(page, "I have saved the code");
    await press(page, "Make a new code");
    await press(page, "Show my vault code");
    await vaultCode.readFrom(newCodeField(page));
    await press(page, "I have saved the code");
    // Until then, the sheet with the code has the same name as the field.
    await expect(stepHeading(page, ENTER)).toBeFocused();
    await vaultCode.enter(field(page), "password app");

    paths.close();
    await press(page, "Check the code");
    await expect(
      stepHeading(page, "Your session ended for safety"),
    ).toBeFocused();
    await expect(page).toHaveURL(/\/setup$/);
    expect(await vaultCode.places()).toEqual([]);
    await press(page, "Start again");
    await expect(
      stepHeading(page, "Save the code that opens your vault"),
    ).toBeFocused();
    expect(paths.method).toBeUndefined();
  },
);

test(
  "a closed vault does not end a code that another tab has tested",
  TAGS,
  async ({ page }) => {
    const paths = new VaultPaths();
    paths.save();
    await paths.start(page);
    await turnOnSetup(page);
    await page.goto("/setup");
    await expect(stepHeading(page, ENTER)).toBeVisible();
    paths.pass();
    paths.close();
    await field(page).fill(OTHER_CODE);
    await field(page).press("Enter");
    await expect(stepHeading(page, "Recovery key")).toBeFocused();
    await expect(page.getByRole("button", { name: "Start again" })).toHaveCount(
      0,
    );
    expect(paths.method).toBe("ACTIVE");
  },
);
