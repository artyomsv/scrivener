import { readFileSync } from "node:fs";
import path from "node:path";
import type { Page } from "@playwright/test";
import {
  expectOpened,
  expectPage,
  me,
  signIn,
  signInAgain,
} from "../../fixtures/login.ts";
import { expectRefusal } from "../../fixtures/listeners.ts";
import { expect, lockInService, test } from "../../fixtures/vaultUser.ts";
import { checkKey, saveNewCode, typeNewKey } from "../documents/newVault.ts";
import {
  hasFacts,
  keyFields,
  keySheet,
  newCodeField,
  press,
  showCode,
  stepHeading,
} from "./setup.ts";

// Each row of the table in part 01, section 9.1, with the real service: a stop, and what comes next time.

const SAVE = "Save the code that opens your vault";
const GONE = "Your code cannot be shown again";
const ENTER = "Enter the code that you saved";
const CONTINUE = "Continue with your set-up";
const KEY_STEP = "Your recovery key opens the vault if the code is lost";
const TYPE = "Type the key from the paper";
const CHECKS = /^\/api\/vault\/checks$/;
const UNLOCK_KEY = /^\/api\/vault\/checks\/[0-9a-f-]{36}\/unlock-key$/;

const NO_UPLOAD = "00000000-0000-4000-8000-000000000000";

/** Each call to an upload that the API has, so a new one is here by itself. */
function uploadCalls(): [method: string, address: string][] {
  const file = path.join(
    import.meta.dirname,
    "../../../ui/src/api/openapi.json",
  );
  const { paths } = JSON.parse(readFileSync(file, "utf8")) as {
    paths: Record<string, object>;
  };
  return Object.entries(paths)
    .filter(([address]) => /^\/api\/uploads(?:\/|$)/.test(address))
    .flatMap(([address, methods]) =>
      Object.keys(methods).map((method): [string, string] => [
        method.toUpperCase(),
        address.replaceAll(/\{[^}]+\}/g, NO_UPLOAD),
      ]),
    );
}

/**
 * No upload works before the end of the set-up. The service first asks for a vault session (part 01,
 * section 10.4), and before a code is saved there is none.
 */
async function expectNoUpload(
  page: Page,
  code: "vault_locked" | "vault_setup_incomplete",
): Promise<void> {
  const calls = uploadCalls();
  expect(calls).toContainEqual(["POST", "/api/uploads"]);
  expect(calls).toContainEqual(["PUT", `/api/uploads/${NO_UPLOAD}/content`]);
  for (const [, address] of calls) {
    expectRefusal(page, {
      path: new RegExp(`^${address}$`),
      status: code === "vault_locked" ? 423 : 409,
    });
  }
  const answers = await page.evaluate(async (all) => {
    const found: string[] = [];
    for (const [method, address] of all) {
      const answer = await fetch(address, {
        method,
        headers: { "X-Docvault-Request": "1" },
      });
      const problem = (await answer.json()) as { code?: string };
      found.push(`${method} ${address} ${problem.code ?? "no code"}`);
    }
    return found;
  }, calls);
  expect(answers).toEqual(
    calls.map(([method, address]) => `${method} ${address} ${code}`),
  );
}

async function comeBack(page: Page, heading: string): Promise<void> {
  await page.reload();
  await expect(stepHeading(page, heading)).toBeVisible();
}

test(
  "T-VCO-01 a stop after each step goes on at the right step, and an untested code or key is of no use",
  { tag: ["@pr", "@no-repeat", "@FR-11", "@FR-03"] },
  async ({ page, makeUser, vaultCode }) => {
    test.slow();
    const user = await makeUser("is set up");
    await signIn(page, user);
    const field = page.getByLabel("Vault code", { exact: true });
    const main = page.getByRole("main");

    await test.step("a code that was only shown is gone, and the empty vault stays", async () => {
      await page.goto("/setup");
      await showCode(page);
      await vaultCode.readFrom(newCodeField(page));
      await comeBack(page, GONE);
      expect(await vaultCode.isShown()).toBe(false);
      await press(page, "Start again");
      await expect(stepHeading(page, SAVE)).toBeFocused();
      await comeBack(page, SAVE);
      await expectNoUpload(page, "vault_locked");
    });

    await test.step("after a logout, a saved code without a test opens nothing", async () => {
      await press(page, "Show my vault code");
      await vaultCode.readFrom(newCodeField(page));
      await press(page, "I have saved the code");
      await expect(stepHeading(page, ENTER)).toBeFocused();
      await press(page, "Stop and continue later");
      await page
        .getByRole("dialog")
        .getByRole("link", { name: "Log out", exact: true })
        .click();
      await expect(page).toHaveURL(/\/welcome$/);
      await expect(main).toContainText("You are logged out.");
      expect((await me(page)).appState).toBe("ANONYMOUS");

      await signInAgain(page, user, "/setup");
      await expect(stepHeading(page, ENTER)).toBeVisible();
      await vaultCode.enter(field, "password app");
      expectRefusal(page, { path: CHECKS, status: 423 });
      await press(page, "Check the code");
      await expect(
        stepHeading(page, "Your session ended for safety"),
      ).toBeFocused();
      await press(page, "Start again");
      await expect(stepHeading(page, SAVE)).toBeFocused();
    });

    await test.step("a saved code goes on with its test while the session is open", async () => {
      await press(page, "Show my vault code");
      await vaultCode.readFrom(newCodeField(page));
      await press(page, "I have saved the code");
      await expect(stepHeading(page, ENTER)).toBeFocused();
      await comeBack(page, ENTER);
      await expectNoUpload(page, "vault_setup_incomplete");
      await vaultCode.enter(field, "password app");
      await press(page, "Check the code");
      await expect(stepHeading(page, KEY_STEP)).toBeFocused();
    });

    await test.step("a tested code stays", async () => {
      await expectNoUpload(page, "vault_setup_incomplete");
      await comeBack(page, CONTINUE);
      await vaultCode.enter(field, "password app");
      await press(page, "Unlock");
      await expect(stepHeading(page, KEY_STEP)).toBeFocused();
    });

    // The page showed three codes. The last one is the tested one, and the two keys come after it.
    const [testedCode, oldKey] = [2, 3];

    await test.step("a reload in step 5 gives a new recovery key", async () => {
      await press(page, "Show my recovery key");
      await vaultCode.readSheet(keySheet(page));
      expect(await hasFacts(page, "Key no. 1, ")).toBe(true);
      await press(page, "I have the key on paper");
      await expect(stepHeading(page, TYPE)).toBeFocused();
      await comeBack(page, CONTINUE);
      await vaultCode.enter(field, "password app", testedCode);
      await press(page, "Unlock");
      await press(page, "Show my recovery key");
      const dialog = page.getByRole("dialog");
      await vaultCode.enter(
        dialog.getByLabel("Vault code", { exact: true }),
        "password app",
        testedCode,
      );
      await dialog
        .getByRole("button", { name: "Confirm", exact: true })
        .click();
      await vaultCode.readSheet(keySheet(page));
      expect(await hasFacts(page, "Key no. 2, ")).toBe(true);
      await press(page, "I have the key on paper");
      await expectNoUpload(page, "vault_setup_incomplete");
    });

    await test.step("the old key does not pass, and the new one ends the set-up", async () => {
      await vaultCode.enterKey(keyFields(page), "paste", oldKey);
      expectRefusal(page, { path: UNLOCK_KEY, status: 422 });
      await press(page, "Check the key");
      await expect(main).toContainText("The key did not open the vault.");
      await vaultCode.enterKey(keyFields(page), "paste");
      await press(page, "Try again");
      await expect(stepHeading(page, /^If you lose all keys/)).toBeFocused();
      expect((await me(page)).appState).toBe("OPEN");
      // The vault is ready and open, so nothing of the set-up comes back.
      await page.reload();
      await expect(page).toHaveURL(/:\d+\/$/);
      await page.goto("/setup");
      await expect(page).toHaveURL(/:\d+\/$/);
    });
  },
);

test(
  "T-VCO-01 a stop before the last answer: the service has taken the key, and the vault is ready",
  { tag: ["@pr", "@no-repeat", "@FR-11", "@FR-03"] },
  async ({ page, makeUser, vaultCode }) => {
    const user = await makeUser("is set up");
    await signIn(page, user);
    await saveNewCode(page, vaultCode);
    await typeNewKey(page, vaultCode);

    await test.step("the page gets no answer to the test of the key", async () => {
      const { promise: taken, resolve } = Promise.withResolvers<number>();
      await page.route("**/api/vault/checks/*/unlock-key", async (route) => {
        const answer = await route.fetch();
        resolve(answer.status());
      });
      await checkKey(page);
      expect(await taken).toBe(200);
      await expect(stepHeading(page, TYPE)).toBeVisible();
    });

    await test.step("the next load opens the app and not the set-up", async () => {
      await page.reload();
      await expectOpened(page, user);
      expect((await me(page)).appState).toBe("OPEN");
      await page.unrouteAll({ behavior: "ignoreErrors" });
    });

    await test.step("the key of the lost answer opens the locked vault", async () => {
      await lockInService(page);
      await page.reload();
      await expectPage(page, "/unlock");
      expect((await me(page)).appState).toBe("LOCKED");
      await vaultCode.enter(
        page.getByLabel("Vault code", { exact: true }),
        "password app",
      );
      await press(page, "Unlock");
      await expectOpened(page, user);
      expect((await me(page)).appState).toBe("OPEN");
    });
  },
);
