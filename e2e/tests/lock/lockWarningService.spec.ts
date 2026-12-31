import type { Page } from "@playwright/test";
import { me } from "../../fixtures/login.ts";
import { expect, test } from "../../fixtures/vaultUser.ts";
import { makeVault } from "../documents/newVault.ts";

// The two ways to more time, with the real service. Only the page gets an end that is near: the real one is
// 15 minutes away.

const IDLE_MILLISECONDS = 15 * 60_000;
/** The service writes no smaller gain (part 01, section 10.3). */
const SMALLEST_GAIN = 15_000;

interface Session {
  id: string;
  idleEndsAt: string;
  totalEndsAt: string;
}

/** The one open session of this user, as the service has it. */
async function session(page: Page): Promise<Session> {
  const items = await page.evaluate(async () => {
    const answer = await fetch("/api/vault/sessions");
    return ((await answer.json()) as { items: Session[] }).items;
  });
  expect(items).toHaveLength(1);
  const [only] = items;
  if (only === undefined) throw new Error("The vault has no session");
  return only;
}

/** The page gets every answer of the service. Only this end of this session is near in it. */
async function shorten(
  page: Page,
  old: Session,
  end: "idleEndsAt" | "totalEndsAt",
): Promise<void> {
  const near = new Date(Date.now() + 110_000).toISOString();
  await page.route(/\/api\/(?:me|changes)(?:\?|$)/, async (route) => {
    const response = await route.fetch();
    const answer = (await response.json()) as Partial<Session>;
    const isOld = Date.parse(answer[end] ?? "") <= Date.parse(old[end]);
    await route.fulfill({
      response,
      json: isOld ? { ...answer, idleEndsAt: near, [end]: near } : answer,
    });
  });
}

test(
  "in the real service, Stay open moves the end, and an unlock before the total end makes a new session",
  { tag: ["@pr", "@no-repeat", "@FR-06"] },
  async ({ page, makeUser, vaultCode }) => {
    test.setTimeout(60_000);
    const user = await makeUser("is set up");
    await makeVault(page, user, vaultCode);
    const dialog = page.getByRole("alertdialog");

    await test.step("Stay open", async () => {
      // No event of the page before moves the end any more.
      await page.goto("/privacy");
      const old = await session(page);
      const oldEnd = Date.parse(old.idleEndsAt);
      await expect
        .poll(() => Date.now() + IDLE_MILLISECONDS - oldEnd, {
          timeout: 25_000,
        })
        .toBeGreaterThan(SMALLEST_GAIN + 1_000);
      await shorten(page, old, "idleEndsAt");
      await page.goto("/documents");
      await expect(dialog).toContainText("Your vault locks soon");
      expect((await session(page)).idleEndsAt).toBe(old.idleEndsAt);

      const asked = page.waitForResponse("**/api/vault/activity");
      await dialog.getByRole("button", { name: "Stay open" }).click();
      expect((await asked).status()).toBe(200);
      await expect(dialog).toHaveCount(0);
      const now = await session(page);
      expect(now.id).toBe(old.id);
      expect(Date.parse(now.idleEndsAt) - oldEnd).toBeGreaterThan(
        SMALLEST_GAIN,
      );
      await expect(page.getByRole("banner")).toContainText(
        /Locks in 1[45] minutes if you do nothing/,
      );
      await page.unrouteAll({ behavior: "ignoreErrors" });
    });

    await test.step("Unlock again now", async () => {
      await page.goto("/privacy");
      const old = await session(page);
      await shorten(page, old, "totalEndsAt");
      await page.goto("/documents");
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
      expect((await session(page)).id).not.toBe(old.id);
      expect((await me(page)).appState).toBe("OPEN");
      expect(await vaultCode.places()).toEqual([]);
      await page.unrouteAll({ behavior: "ignoreErrors" });
    });
  },
);
