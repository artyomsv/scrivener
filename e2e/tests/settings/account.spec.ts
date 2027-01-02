import {
  expect,
  expectPage,
  signIn,
  test as loginTest,
} from "../../fixtures/login.ts";
import { test } from "../../fixtures/listeners.ts";
import { comeBack, FakeAccount, openAccount } from "./account.ts";

const TAGS = { tag: ["@pr", "@FR-16"] };

loginTest(
  "with the flag off, the real page says so and has no button that deletes",
  TAGS,
  async ({ page, makeUser }) => {
    await signIn(page, await makeUser("is set up"));
    await page.goto("/settings/account");
    const main = page.getByRole("main");
    await expect(main).toContainText("The app cannot delete an account yet.");
    await expect(main.getByRole("button", { name: /delete/i })).toHaveCount(0);
    await expect(main.getByRole("radio")).toHaveCount(0);
  },
);

loginTest(
  "after the new login, the real service leads back to the page of the account",
  TAGS,
  async ({ page, makeUser }) => {
    await signIn(page, await makeUser("is set up"));
    // Only the button is turned on, and only in this browser. The test sends no deletion.
    await page.route("**/api/public-config", async (route) => {
      const answer = await route.fetch();
      const facts = (await answer.json()) as object;
      const features = ["account-deletion"];
      await route.fulfill({ response: answer, json: { ...facts, features } });
    });
    await page.goto("/settings/account");
    await page.getByRole("button", { name: "Log in again" }).click();
    await expect(
      page.getByRole("textbox", { name: "Type DELETE to confirm" }),
    ).toBeVisible();
    await expectPage(page, "/settings/account");
    expect(await page.evaluate(() => sessionStorage.length)).toBe(0);
  },
);

test(
  "another person has logged in: the page sends no deletion and no cancel",
  TAGS,
  async ({ page }) => {
    const service = new FakeAccount();
    service.state = "locked";
    await service.start(page);
    await openAccount(page);
    await comeBack(page, "ASKED");
    const main = page.getByRole("main");
    await expect(main).toContainText("the account of TEST-a@example.invalid.");
    const other = "Another login is active in this browser now.";

    await page.getByRole("textbox").fill("DELETE");
    service.loginMark = "TEST-mark-b";
    await main.getByRole("button", { name: /in 7 days$/ }).click();
    await expect(main).toContainText(other);

    service.state = "closing";
    await page.reload();
    const cancel = main.getByRole("button", { name: "Cancel the deletion" });
    await expect(cancel).not.toHaveAttribute("aria-disabled", "true");
    await expect(main).not.toContainText(other);
    service.loginMark = "TEST-mark-c";
    await cancel.click();
    await expect(main).toContainText(other);
    expect(service.asked).toEqual([]);
  },
);

test(
  "a deletion in 7 days and its cancel, only with the keyboard, in both tabs",
  TAGS,
  async ({ page }) => {
    const service = new FakeAccount();
    service.state = "no-vault";
    await service.start(page);
    await openAccount(page);
    await page.evaluate(() => {
      sessionStorage.setItem("docvault.login", "ASKED");
    });
    await page.reload();
    const other = await page.context().newPage();
    await openAccount(other);
    await expect(other.getByRole("main")).toContainText("no finished vault");

    const button = page.getByRole("button", {
      name: "Delete my account in 7 days",
    });
    await page.getByRole("textbox").focus();
    await page.keyboard.type("DELET");
    await expect(button).toHaveAttribute("aria-disabled", "true");
    await button.press("Enter");
    await page.getByRole("textbox").focus();
    await page.keyboard.press("End");
    await page.keyboard.type("E");
    await expect(button).not.toHaveAttribute("aria-disabled", "true");
    expect(service.asked).toEqual([]);
    await page.keyboard.press("Tab");
    await expect(button).toBeFocused();
    await page.keyboard.press("Enter");

    const planned = "Your account is deleted on 08.01.1970.";
    await expect(page.getByRole("heading", { name: planned })).toBeFocused();
    await expect(other.getByRole("heading", { name: planned })).toBeVisible();

    const cancel = page.getByRole("button", { name: "Cancel the deletion" });
    await expect(cancel).not.toHaveAttribute("aria-disabled", "true");
    await cancel.press("Enter");
    const kept = "The deletion is cancelled. Your account stays.";
    await expect(page.getByRole("main")).toContainText(kept);
    await expect(
      other.getByRole("heading", { level: 3, name: "Delete my account" }),
    ).toBeVisible();
    expect(service.asked).toEqual(["POST", "DELETE"]);
    await other.close();
  },
);
