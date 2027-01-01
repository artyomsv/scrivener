import { expect, test } from "../../fixtures/listeners.ts";
import { KeysVault, openKeys } from "./keys.ts";

test(
  "a link and Back ask before a typed name is lost",
  { tag: ["@pr", "@NFR-67"] },
  async ({ page }) => {
    await page.setViewportSize({ width: 1280, height: 900 });
    const vault = new KeysVault();
    vault.state = "named";
    await vault.start(page);
    await page.goto("/settings");
    await page.getByRole("link", { name: "Keys", exact: true }).click();
    const field = page.getByRole("textbox", { name: /^Name/ });
    const question = page.getByRole("dialog", {
      name: "Leave without saving?",
    });
    const sessions = page.getByRole("link", { name: "Sessions", exact: true });
    async function back(): Promise<void> {
      await page.evaluate(() => {
        history.back();
      });
    }
    async function answer(name: string): Promise<void> {
      await question.getByRole("button", { name, exact: true }).click();
      await expect(question).toHaveCount(0);
    }
    async function typeName(): Promise<void> {
      await page.getByRole("button", { name: "Change the name" }).click();
      await field.fill("TEST box");
    }

    await typeName();
    for (const leave of [() => sessions.click(), back]) {
      await leave();
      await answer("Stay here");
      await expect(page).toHaveURL(/\/settings\/keys$/);
      await expect(field).toHaveValue("TEST box");
    }

    await back();
    await answer("Leave");
    await expect(page).toHaveURL(/\/settings$/);

    await openKeys(page);
    await typeName();
    await sessions.click();
    await answer("Leave");
    await expect(page).toHaveURL(/\/settings\/sessions$/);

    // Without a typed text there is no question.
    await back();
    await expect(page.getByRole("main")).toContainText("2 keys open");
    await sessions.click();
    await expect(page).toHaveURL(/\/settings\/sessions$/);
    await expect(question).toHaveCount(0);
  },
);

test(
  "the browser asks at a reload with a typed name, but not at a logout",
  { tag: ["@pr", "@NFR-67"] },
  async ({ page }) => {
    await page.setViewportSize({ width: 1280, height: 900 });
    const vault = new KeysVault();
    vault.state = "named";
    await vault.start(page);
    // With "<!doctype html>": Firefox writes a line about a page without it.
    await page.route("**/api/auth/logout", (route) =>
      route.fulfill({
        contentType: "text/html",
        body: "<!doctype html><title>TEST</title><h1>TEST logout</h1>",
      }),
    );
    const asked: string[] = [];
    page.on("dialog", (dialog) => {
      asked.push(dialog.type());
      void dialog.accept();
    });
    const field = page.getByRole("textbox", { name: /^Name/ });
    async function typeName(): Promise<void> {
      await page.getByRole("button", { name: "Change the name" }).click();
      await field.fill("TEST box");
    }

    await openKeys(page);
    await typeName();
    // Shows that this test sees the question of the browser.
    await page.reload();
    expect(asked).toEqual(["beforeunload"]);

    await typeName();
    await page.getByRole("button", { name: "Vault: more actions" }).click();
    await page.getByRole("menuitem", { name: "Log out", exact: true }).click();
    await expect(
      page.getByRole("heading", { name: "TEST logout" }),
    ).toBeVisible();
    expect(asked).toEqual(["beforeunload"]);
  },
);
