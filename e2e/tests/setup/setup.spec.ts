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

const SAVE = "Save the code that opens your vault";
const ENTER = "Enter the code that you saved";
const GONE = "Your code cannot be shown again";
const TAGS = { tag: ["@pr", "@no-repeat", "@FR-02", "@NFR-67"] };

async function openSetup(page: Page): Promise<VaultPaths> {
  const paths = new VaultPaths();
  await paths.start(page);
  await turnOnSetup(page);
  await page.goto("/setup");
  return paths;
}

function sheet(page: Page) {
  return page.getByRole("region", { name: "Vault code", exact: true });
}

test(
  "T-VCO-12 the set-up shows a new code after the click and keeps it nowhere",
  TAGS,
  async ({ page, vaultCode }) => {
    const paths = await openSetup(page);
    await expect(
      stepHeading(page, "What happens with your papers"),
    ).toBeVisible();
    await press(page, "I have read this");
    await expect(stepHeading(page, SAVE)).toBeFocused();
    await expect(newCodeField(page)).toHaveCount(0);
    expect(paths.calls).toEqual([]);

    await press(page, "Show my vault code");
    await vaultCode.readFrom(newCodeField(page));
    // The search for the whole code does not see the 9 parts of the sheet.
    await expect(sheet(page)).toContainText(/(?:[0-9A-HJKMNP-TV-Z]{4}\s*){9}/);
    expect(await vaultCode.places()).toEqual(["field"]);
    await expect(
      page.getByRole("heading", { name: "For your password app" }),
    ).toBeVisible();
    await expect(newCodeField(page)).toHaveAttribute("type", "password");
    await expect(
      page.getByRole("button", { name: "Show the vault code" }),
    ).toHaveCount(0);
    await expect(stepHeading(page, SAVE)).toBeFocused();
    expect(paths.calls).toEqual(["POST /api/vault", "POST /api/vault/methods"]);

    await press(page, "I have saved the code");
    await expect(stepHeading(page, ENTER)).toBeFocused();
    await expect(sheet(page)).toHaveCount(0);
    expect(paths.calls.slice(2)).toEqual(KEY_CALLS);
    expect(await vaultCode.places()).toEqual([]);
  },
);

test(
  "a code that was shown is gone after a reload, after Back and in a second tab",
  TAGS,
  async ({ page, vaultCode }) => {
    const paths = await openSetup(page);
    await showCode(page);
    await vaultCode.readFrom(newCodeField(page));

    const second = await page.context().newPage();
    await second.goto("/setup");
    await expect(stepHeading(second, GONE)).toBeVisible();
    await expect(newCodeField(second)).toHaveCount(0);
    await second.close();
    // The first tab still has it: nobody has started again.
    await expect(newCodeField(page)).toBeVisible();

    await page.reload();
    await expect(stepHeading(page, GONE)).toBeVisible();
    expect(await vaultCode.places()).toEqual([]);

    await press(page, "Start again");
    await expect(stepHeading(page, SAVE)).toBeFocused();
    await press(page, "Show my vault code");
    await vaultCode.readFrom(newCodeField(page));
    await page.getByRole("link", { name: "Privacy", exact: true }).click();
    await expect(page).toHaveURL(/\/privacy$/);
    await page.goBack();
    await expect(stepHeading(page, GONE)).toBeVisible();
    expect(await vaultCode.places()).toEqual([]);
    expect(paths.calls).toEqual([
      "POST /api/vault",
      "POST /api/vault/methods",
      "POST /api/vault",
      "POST /api/vault/methods",
    ]);
  },
);

test(
  "both texts of the new entry can be copied",
  TAGS,
  async ({ page, vaultCode, browserName }) => {
    // Without a window, this browser cannot ask, so it refuses. The other two do not ask.
    if (browserName === "chromium") {
      await page.context().grantPermissions(["clipboard-write"]);
    }
    await openSetup(page);
    await showCode(page);
    const code = newCodeField(page);
    await vaultCode.readFrom(code);
    await page.evaluate(() => {
      // A place to paste into. No page of the set-up has one.
      const area = document.createElement("textarea");
      area.setAttribute("aria-label", "TEST paste");
      document.body.append(area);
    });
    const area = page.getByRole("textbox", { name: "TEST paste" });

    await press(page, "Copy the user name");
    await expect(sheet(page)).toContainText(
      "The user name is in the clipboard.",
    );
    await area.press("ControlOrMeta+v");
    await expect(area).toHaveValue(/ vault$/);
    await area.press("ControlOrMeta+a");

    await press(page, "Copy the code");
    await expect(sheet(page)).toContainText("The code is in the clipboard.");
    await area.press("ControlOrMeta+v");
    const isSame = async () =>
      (await area.inputValue()) === (await code.inputValue());
    await expect.poll(isSame).toBe(true);

    await page.reload();
    await expect(stepHeading(page, GONE)).toBeVisible();
  },
);
