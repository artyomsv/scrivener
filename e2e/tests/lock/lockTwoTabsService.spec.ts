import type { Page } from "@playwright/test";
import { expect, test } from "../../fixtures/vaultUser.ts";
import { target } from "../../target.ts";
import { makeVault } from "../documents/newVault.ts";
import { comeBack } from "./lock.ts";
import { emptyAt, isSameContent, toldUntilNow, watchTab } from "./twoTabs.ts";

// Two tabs and the real service (part 08, section 4). Only the end of the session is made near for the first tab,
// and the poll of the second one is sent late, with the cookie that the browser had before the new unlock.

const SESSION = "__Host-docvault";
/** Part 08, section 4. */
const TARGET = 1_000;

/** All cookies as the browser sends them now to the service. The one of the login is only for "/api". */
async function cookiesOf(page: Page): Promise<string> {
  const cookies = await page
    .context()
    .cookies(new URL("/api/me", target.baseUrl).href);
  expect(cookies.map(({ name }) => name)).toContain(SESSION);
  return cookies.map(({ name, value }) => `${name}=${value}`).join("; ");
}

/** A call that is not from this browser. It has only the cookies that the test gives it. */
function callFromElsewhere(
  path: string,
  cookies: string,
  body?: object,
): Promise<Response> {
  return fetch(new URL(path, target.baseUrl), {
    headers: {
      Cookie: cookies,
      "X-Requested-With": "JavaScript",
      "X-Docvault-Request": "1",
      Origin: new URL(target.baseUrl).origin,
      ...(body !== undefined && { "Content-Type": "application/json" }),
    },
    ...(body !== undefined && { method: "POST", body: JSON.stringify(body) }),
  });
}

test(
  "T-UIX-03 in the real service, a late answer for the old session locks no other tab, and a lock from elsewhere locks both",
  { tag: ["@pr", "@no-repeat", "@FR-06", "@NFR-67"] },
  async ({ page, makeUser, vaultCode }) => {
    test.setTimeout(60_000);
    const user = await makeUser("is set up");
    await makeVault(page, user, vaultCode);
    const second = await page.context().newPage();
    await second.goto("/documents");
    await expect(second.getByRole("heading", { level: 1 })).toBeVisible();

    await test.step("an answer for the session before the new unlock", async () => {
      const near = new Date(Date.now() + 110_000).toISOString();
      const old = await cookiesOf(page);
      let isNew = false;
      await page.route(/\/api\/(?:me|changes)(?:\?|$)/, async (route) => {
        const response = await route.fetch();
        const answer = (await response.json()) as object;
        const ends = { idleEndsAt: near, totalEndsAt: near };
        await route.fulfill({
          response,
          json: isNew ? answer : { ...answer, ...ends },
        });
      });
      await page.goto("/documents");
      const dialog = page.getByRole("alertdialog");
      await dialog
        .getByRole("button", { name: "Unlock again now", exact: true })
        .click();
      await vaultCode.enter(
        dialog.getByLabel("Vault code", { exact: true }),
        "password app",
        0,
      );
      await watchTab(page);
      const answered = page.waitForResponse("**/unlock-key");
      await page.route("**/unlock-key", async (route) => {
        isNew = true;
        await route.continue();
      });
      await dialog.getByRole("button", { name: "Unlock", exact: true }).click();
      expect((await answered).status()).toBe(200);
      await expect(dialog).toHaveCount(0);
      expect(await cookiesOf(page)).not.toBe(old);

      // The tab has heard of the new unlock, and it reads its data again. Then its late poll comes.
      await expect(second).toHaveURL(/\/documents$/);
      await watchTab(second);
      const states: string[] = [];
      await second.route(
        /\/api\/changes(?:\?|$)/,
        async (route) => {
          const answer = await callFromElsewhere("/api/changes", old);
          const json = (await answer.json()) as { appState: string };
          states.push(`${String(answer.status)} ${json.appState}`);
          await route.fulfill({ json });
        },
        { times: 1 },
      );
      await comeBack(second);
      await emptyAt(second);
      await expect(second).toHaveURL(/\/documents$/);
      await expect(second.getByRole("heading", { level: 1 })).toBeVisible();
      expect(states).toEqual(["200 LOCKED"]);
      // The second tab is open again, so its question is over, and it tells nobody anything later.
      expect(await toldUntilNow(page, second)).toEqual(["opened"]);
      expect(await isSameContent(page)).toBe(true);
      await expect(page).toHaveURL(/\/documents$/);
    });

    await test.step("a lock from elsewhere", async () => {
      // A new load: the tab believes the next "locked" without a question for one minute.
      await second.reload();
      await expect(second.getByRole("heading", { level: 1 })).toBeVisible();
      await watchTab(second);
      const lock = await callFromElsewhere(
        "/api/vault/lock",
        await cookiesOf(page),
        { scope: "ALL" },
      );
      expect(lock.status).toBe(204);
      await comeBack(second);
      const heard = await emptyAt(second);
      expect((await emptyAt(page)) - heard).toBeLessThan(TARGET);
      for (const tab of [page, second]) {
        await expect(tab).toHaveURL(/\/unlock$/);
      }
    });
    await page.unrouteAll({ behavior: "ignoreErrors" });
  },
);
