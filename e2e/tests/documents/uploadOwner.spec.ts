import type { APIResponse, Cookie, Page } from "@playwright/test";
import { expect, expectRefusal } from "../../fixtures/listeners.ts";
import { lockInService, test } from "../../fixtures/vaultUser.ts";
import { chooseFiles, openDocuments, pdf, rowsOf } from "./documents.ts";
import { makeVault } from "./newVault.ts";

// The login changes between the last question of the page and the announcement (part 08, section 3.5). Only
// the real service can see it. uploadPanel.spec.ts shows what the page does when it sees the change itself.

/** Another person has logged in and unlocked in this browser. At no moment the browser has no login. */
async function useLogin(page: Page, cookies: readonly Cookie[]): Promise<void> {
  const context = page.context();
  const names = new Set(cookies.map(({ name }) => name));
  await context.addCookies(cookies);
  for (const { name } of await context.cookies()) {
    if (!names.has(name)) await context.clearCookies({ name });
  }
}

/** Of the person whose login the browser has now. */
function countUploads(page: Page): Promise<number> {
  return page.evaluate(async () => {
    const answer = await fetch("/api/uploads");
    if (!answer.ok)
      throw new Error(`The list answers ${String(answer.status)}`);
    return ((await answer.json()) as { total: number }).total;
  });
}

test(
  "T-UPL-07 a file goes into no other vault when the login changes between the last question and the announcement",
  { tag: ["@pr", "@FR-20", "@NFR-11"] },
  async ({ page, makeUser, vaultCode }) => {
    // Two whole set-ups.
    test.setTimeout(90_000);
    const context = page.context();

    const second = await makeUser("is set up");
    await test.step("the second person makes a vault", () =>
      makeVault(page, second, vaultCode));
    await page.goto("/privacy");
    const ofSecond = await context.cookies();
    await context.clearCookies();

    const first = await makeUser("is set up");
    await test.step("the first person makes a vault", () =>
      makeVault(page, first, vaultCode));
    await openDocuments(page);
    // The page of a vault without documents has the drop area itself, and the files open the panel.
    const panel = page.getByRole("complementary");
    const ofFirst = await context.cookies();

    /** The mark that each announcement names. */
    const named: (string | undefined)[] = [];
    let contents = 0;
    context.on("request", (request) => {
      const { pathname } = new URL(request.url());
      if (request.method() === "PUT" && pathname.endsWith("/content")) {
        contents += 1;
      }
      if (request.method() === "POST" && pathname === "/api/uploads") {
        named.push(request.headers()["x-docvault-login"]);
      }
    });

    let markOfFirst: string | undefined;
    try {
      await test.step("the login changes while the page gets the answer that it is still the first person", async () => {
        let answer: Promise<APIResponse> | undefined;
        // Another part of the page can ask first. So each question before the announcement gets this answer.
        await page.route("**/api/me", async (route) => {
          if (named.length > 0) {
            await route.continue();
            return;
          }
          answer ??= route.fetch().then(async (response) => {
            const { loginMark } = (await response.json()) as {
              loginMark?: string;
            };
            markOfFirst = loginMark;
            await useLogin(page, ofSecond);
            return response;
          });
          await route.fulfill({ response: await answer });
        });
        expectRefusal(page, { path: /^\/api\/uploads$/, status: 409 });
        const refusal = page.waitForResponse(
          (response) =>
            response.request().method() === "POST" &&
            new URL(response.url()).pathname === "/api/uploads",
        );
        await chooseFiles(page, page.getByRole("main"), [
          pdf("TEST-Brief.pdf"),
          { name: "TEST-Leer.pdf", content: "" },
        ]);
        expect(await (await refusal).json()).toMatchObject({
          code: "other_login",
        });
      });

      await test.step("the page drops all files and says why", async () => {
        await expect(panel).toContainText(
          "Files were removed because the login changed.",
        );
        await expect(rowsOf(panel)).toHaveCount(0);
        await expect(panel.getByRole("status")).toHaveText(
          "0 of 0 sent. 0 not sent.",
        );
      });

      await test.step("neither person has an upload", async () => {
        expect(await countUploads(page)).toBe(0);
        await page.goto("/privacy");
        await useLogin(page, ofFirst);
        expect(await countUploads(page)).toBe(0);
      });
    } finally {
      // The service has places for only 8 open vaults. The end of the test locks the other one.
      await page.goto("/privacy");
      await useLogin(page, ofFirst);
      await lockInService(page);
      await useLogin(page, ofSecond);
    }

    // True or false: a red line would show the mark.
    expect(named).toHaveLength(1);
    expect(markOfFirst !== undefined && named[0] === markOfFirst).toBe(true);
    expect(contents).toBe(0);
  },
);
