import type { Page } from "@playwright/test";
import { expectOpened, me, signIn, signInAgain } from "../../fixtures/login.ts";
import { expectRefusal } from "../../fixtures/listeners.ts";
import type { TestUser } from "../../fixtures/users.ts";
import { expect, lockInService, test } from "../../fixtures/vaultUser.ts";
import {
  hasFacts,
  keyFields,
  keySheet,
  newCodeField,
  press,
  printsOnlySheet,
  showCode,
  stepHeading,
  TESTED_CODE,
} from "./setup.ts";

// The whole way of a new user, from the login to the open vault. No answer of the service is a fake and no
// setting is changed. The page makes its real random secrets here, so nobody outside the browser knows a
// key of this test.

const UNLOCK_KEY = /^\/api\/vault\/checks\/[0-9a-f-]{36}\/unlock-key$/;
const KEY_STEP = "Your recovery key opens the vault if the code is lost";
const REFUSED = "This key does not open your vault.";
const TAGS = ["@pr", "@no-repeat", "@FR-02", "@FR-03", "@FR-17"];

/** Sends what is in the field. The service refuses it. */
async function sendRefused(
  page: Page,
  button: string,
  sentence: string,
): Promise<void> {
  expectRefusal(page, { path: UNLOCK_KEY, status: 422 });
  await press(page, button);
  await expect(page.getByRole("main")).toContainText(sentence);
}

/** The service refuses a good code of another vault. */
async function enterOtherCode(
  page: Page,
  button: string,
  sentence: string,
): Promise<void> {
  const field = page.getByLabel("Vault code", { exact: true });
  await field.fill(TESTED_CODE);
  await sendRefused(page, button, sentence);
  await expect(field).toHaveValue("");
}

/** The vault that the service has for this user now. */
function vaultId(page: Page): Promise<string> {
  return page.evaluate(async () => {
    const answer = await fetch("/api/vault");
    return ((await answer.json()) as { id: string }).id;
  });
}

async function lock(page: Page): Promise<void> {
  await press(page, "Lock now");
  await expect(page).toHaveURL(/\/unlock$/);
  await expect(page.getByRole("main")).toContainText("You locked your vault.");
  expect((await me(page)).appState).toBe("LOCKED");
}

interface Session {
  id: string;
  totalEndsAt: string;
}

/** The open sessions of this user, as the service has them. */
function sessions(page: Page): Promise<Session[]> {
  return page.evaluate(async () => {
    const answer = await fetch("/api/vault/sessions");
    return ((await answer.json()) as { items: Session[] }).items;
  });
}

/** The page gets every answer of the service, but the end of this one session is near in it. */
async function shorten(page: Page, { totalEndsAt }: Session): Promise<void> {
  const near = new Date(Date.now() + 110_000).toISOString();
  await page.route(/\/api\/(?:me|changes)(?:\?|$)/, async (route) => {
    const response = await route.fetch();
    const answer = (await response.json()) as Partial<Session>;
    const isOld = answer.totalEndsAt === totalEndsAt;
    await route.fulfill({
      response,
      json: isOld ? { ...answer, idleEndsAt: near, totalEndsAt: near } : answer,
    });
  });
}

/** The last step, after the test of the recovery key. */
async function openNewVault(page: Page, user: TestUser): Promise<void> {
  await expect(
    stepHeading(
      page,
      "If you lose all keys, the data is gone. We cannot help.",
    ),
  ).toBeFocused();
  await page
    .getByRole("checkbox", { name: "I understand this" })
    .press("Space");
  await press(page, "Open my vault");
  await expectOpened(page, user);
  expect((await me(page)).appState).toBe("OPEN");
}

test(
  "the real service takes both keys of the set-up, and each one opens the vault again",
  { tag: TAGS },
  async ({ page, makeUser, vaultCode }) => {
    const user = await makeUser("is set up");
    const field = page.getByLabel("Vault code", { exact: true });

    await test.step("the login leads a new user to the set-up", async () => {
      await signIn(page, user);
      await expect(page).toHaveURL(/\/setup$/);
    });

    await test.step("steps 1 to 3 save and test the code", async () => {
      await showCode(page);
      await vaultCode.readFrom(newCodeField(page));
      await press(page, "I have saved the code");
      await expect(
        stepHeading(page, "Enter the code that you saved"),
      ).toBeFocused();
      expect(await vaultCode.places()).toEqual([]);
      await enterOtherCode(
        page,
        "Check the code",
        "The code did not open the vault.",
      );
      await vaultCode.enter(field, "password app");
      await press(page, "Try again");
      await expect(stepHeading(page, KEY_STEP)).toBeFocused();
      expect((await me(page)).appState).toBe("SETUP");
    });

    await test.step("the tested code goes on with a closed set-up", async () => {
      await lockInService(page);
      await page.reload();
      await expect(
        stepHeading(page, "Continue with your set-up"),
      ).toBeVisible();
      await vaultCode.enter(field, "password app");
      await press(page, "Unlock");
      await expect(stepHeading(page, KEY_STEP)).toBeFocused();
    });

    await test.step("steps 4 to 6 save and test the recovery key", async () => {
      await press(page, "Show my recovery key");
      await vaultCode.readSheet(keySheet(page));
      expect(await hasFacts(page, "Key no. 1, ")).toBe(true);
      expect(await printsOnlySheet(page)).toBe(false);
      await page.emulateMedia({ media: "print" });
      expect(await printsOnlySheet(page)).toBe(true);
      await page.emulateMedia({ media: "screen" });
      await press(page, "I have the key on paper");
      await expect(
        stepHeading(page, "Type the key from the paper"),
      ).toBeFocused();
      expect(await vaultCode.places()).toEqual([]);
      await vaultCode.enterKey(keyFields(page), "typing");
      await press(page, "Check the key");
      await openNewVault(page, user);
    });

    for (const [name, which] of [
      ["vault code", 0],
      ["recovery key", 1],
    ] as const) {
      await test.step(`the ${name} opens the locked vault`, async () => {
        await lock(page);
        await enterOtherCode(page, "Unlock", REFUSED);
        await vaultCode.enter(field, "password app", which);
        await press(page, "Unlock");
        await expectOpened(page, user);
        expect((await me(page)).appState).toBe("OPEN");
        expect(await vaultCode.places()).toEqual([]);
      });
    }

    await test.step("an unlock before the total end keeps the page and ends the old session", async () => {
      const [old, ...others] = await sessions(page);
      expect(others).toEqual([]);
      if (old === undefined) throw new Error("The vault has no session");
      await shorten(page, old);
      await page.goto("/documents");
      const dialog = page.getByRole("alertdialog");
      await expect(dialog).toContainText("Your session ends soon");
      await dialog
        .getByRole("button", { name: "Unlock again now", exact: true })
        .click();
      await vaultCode.enter(
        dialog.getByLabel("Vault code", { exact: true }),
        "password app",
        0,
      );
      await dialog.getByRole("button", { name: "Unlock", exact: true }).click();
      await expect(dialog).toHaveCount(0);
      await expect(page).toHaveURL(/\/documents$/);
      const now = await sessions(page);
      expect(now).toHaveLength(1);
      expect(now[0]?.id).not.toBe(old.id);
      expect((await me(page)).appState).toBe("OPEN");
      expect(await vaultCode.places()).toEqual([]);
      await page.unrouteAll({ behavior: "ignoreErrors" });
    });
  },
);

test(
  "in the real service, a new code and a new recovery key replace the saved ones",
  { tag: [...TAGS, "@FR-18"] },
  async ({ page, makeUser, vaultCode }) => {
    const user = await makeUser("is set up");
    await signIn(page, user);
    const field = page.getByLabel("Vault code", { exact: true });
    // The page shows them in this order.
    const [savedCode, newCode, oldKey] = [1, 2, 3];

    await test.step("Start again gives a new vault", async () => {
      await page.goto("/setup");
      await showCode(page);
      await vaultCode.readFrom(newCodeField(page));
      const first = await vaultId(page);
      await page.reload();
      await press(page, "Start again");
      await expect(
        stepHeading(page, "Save the code that opens your vault"),
      ).toBeFocused();
      const second = await vaultId(page);
      expect(second).toMatch(/^[0-9a-f-]{36}$/);
      expect(second).not.toBe(first);
    });

    await test.step("a new code replaces the saved one", async () => {
      await press(page, "Show my vault code");
      await vaultCode.readFrom(newCodeField(page));
      await press(page, "I have saved the code");
      await press(page, "Make a new code");
      await press(page, "Show my vault code");
      await vaultCode.readFrom(newCodeField(page));
      await press(page, "I have saved the code");
      await expect(
        stepHeading(page, "Enter the code that you saved"),
      ).toBeFocused();
      await vaultCode.enter(field, "password app", savedCode);
      await sendRefused(
        page,
        "Check the code",
        "The code did not open the vault.",
      );
      await vaultCode.enter(field, "password app", newCode);
      await press(page, "Try again");
      await expect(stepHeading(page, KEY_STEP)).toBeFocused();
    });

    const onlyOne =
      "Only one vault code opens your vault now: the one that passed its test.";
    await test.step("an older code in a second tab opens nothing, and no page calls it the right one", async () => {
      await expect(page.getByRole("main")).toContainText(onlyOne);
      const second = await page.context().newPage();
      const main = second.getByRole("main");
      const other = second.getByLabel("Vault code", { exact: true });
      await second.goto("/setup");
      await expect(
        stepHeading(second, "Continue with your set-up"),
      ).toBeVisible();
      await vaultCode.enter(other, "password app", savedCode);
      await sendRefused(second, "Unlock", REFUSED);
      await expect(main).not.toContainText("Delete");
      await vaultCode.enter(other, "password app", newCode);
      await second
        .getByRole("button", { name: /^(?:Unlock|Try again)$/ })
        .click();
      await expect(stepHeading(second, KEY_STEP)).toBeVisible();
      await expect(main).toContainText(onlyOne);
      await second.close();
      await page.bringToFront();
    });

    await test.step("after a new login, step 4 says it again", async () => {
      await press(page, "Stop and continue later");
      await page
        .getByRole("dialog")
        .getByRole("link", { name: "Log out", exact: true })
        .click();
      await expect(page).toHaveURL(/\/welcome$/);
      await signInAgain(page, user, "/setup");
      await vaultCode.enter(field, "password app", newCode);
      await press(page, "Unlock");
      await expect(stepHeading(page, KEY_STEP)).toBeFocused();
      await expect(page.getByRole("main")).toContainText(onlyOne);
    });

    await test.step("a saved recovery key ends only after a fresh check", async () => {
      await press(page, "Show my recovery key");
      await vaultCode.readSheet(keySheet(page));
      expect(await hasFacts(page, "Key no. 1, ")).toBe(true);
      await press(page, "I have the key on paper");
      await press(page, "Make a new key");
      await press(page, "Show my recovery key");
      const dialog = page.getByRole("dialog", {
        name: "Confirm with your key",
        exact: true,
      });
      await vaultCode.enter(
        dialog.getByLabel("Vault code", { exact: true }),
        "password app",
        newCode,
      );
      await dialog
        .getByRole("button", { name: "Confirm", exact: true })
        .click();
      await vaultCode.readSheet(keySheet(page));
      expect(await hasFacts(page, "Key no. 2, ")).toBe(true);
      await expect(page.getByRole("main")).toContainText(
        "An older paper with a recovery key does not work any more.",
      );
    });

    await test.step("only the new paper opens the vault", async () => {
      await press(page, "I have the key on paper");
      await expect(
        stepHeading(page, "Type the key from the paper"),
      ).toBeFocused();
      await vaultCode.enterKey(keyFields(page), "paste", oldKey);
      await sendRefused(
        page,
        "Check the key",
        "The key did not open the vault. It is not used.",
      );
      await expect(keyFields(page).first()).toHaveValue("");
      await vaultCode.enterKey(keyFields(page), "paste");
      await press(page, "Try again");
      await openNewVault(page, user);

      await lock(page);
      await vaultCode.enter(field, "password app", oldKey);
      await sendRefused(page, "Unlock", REFUSED);
      await vaultCode.enter(field, "password app");
      await press(page, "Unlock");
      await expectOpened(page, user);
      expect((await me(page)).appState).toBe("OPEN");
      expect(await vaultCode.places()).toEqual([]);
    });
  },
);
