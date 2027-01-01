import type { Page, Route } from "@playwright/test";
import { codeField, codeOf, expectSignedIn, sendPassword, LOGIN_WORDS } from "../../fixtures/login.ts";
import { expect, test } from "../../fixtures/login.ts";

// Trial. The two files of the login page that did not load once in Firefox.
const FILES = /\/js\/(?:authChecker|passwordVisibility)\.js$/;

/** Holds both files of the page after the password for a while. Says how many requests it held. */
async function holdOnTheCodePage(page: Page): Promise<() => number> {
  let held = 0;
  let afterPassword = false;
  page.context().on("request", (request) => {
    if (request.method() === "POST" && request.isNavigationRequest()) afterPassword = true;
  });
  await page.context().route(FILES, async (route: Route) => {
    if (afterPassword) {
      held += 1;
      await new Promise((done) => setTimeout(done, 2000));
    }
    await route.continue().catch(() => undefined);
  });
  return () => held;
}

async function enterAndSend(page: Page, code: string): Promise<void> {
  const field = codeField(page);
  await expect(field).toBeEditable();
  await field.evaluate((element: HTMLInputElement, text) => {
    element.value = text;
  }, code);
  await page.getByRole("button", { name: LOGIN_WORDS.en.logIn, exact: true }).click();
}

test("PROBE headers", async ({ page, makeUser }) => {
  page.context().on("response", (response) => {
    const { pathname } = new URL(response.url());
    if (!FILES.test(pathname)) return;
    void response.allHeaders().then((headers) => {
      console.log("PROBE file", pathname.replace(/.*\/js\//, ""), response.status(), JSON.stringify({
        cache: headers["cache-control"], type: headers["content-type"], length: headers["content-length"],
        encoding: headers["content-encoding"], etag: headers["etag"], vary: headers["vary"],
      }));
    });
  });
  const user = await makeUser("is set up");
  await sendPassword(page, user);
  await expect(codeField(page)).toBeVisible();
  await page.waitForLoadState("load");
  const entries = await page.evaluate(() =>
    performance.getEntriesByType("resource").map((entry) => {
      const one = entry as PerformanceResourceTiming;
      return `${one.name.replace(/.*\//, "")} transfer=${String(one.transferSize)} ms=${String(Math.round(one.duration))}`;
    }),
  );
  console.log("PROBE code page", JSON.stringify(entries));
  await enterAndSend(page, codeOf(user));
  await expectSignedIn(page, user);
});

test("PROBE held, without the wait", async ({ page, makeUser }) => {
  const user = await makeUser("is set up");
  const held = await holdOnTheCodePage(page);
  await sendPassword(page, user);
  await enterAndSend(page, codeOf(user));
  await expectSignedIn(page, user);
  console.log("PROBE signed in without the wait, held files:", held());
  expect(held()).toBeGreaterThan(0);
});

test("PROBE held, with the wait", async ({ page, makeUser }) => {
  const user = await makeUser("is set up");
  const held = await holdOnTheCodePage(page);
  await sendPassword(page, user);
  await expect(codeField(page)).toBeVisible();
  await page.waitForLoadState("load");
  await enterAndSend(page, codeOf(user));
  await expectSignedIn(page, user);
  console.log("PROBE signed in with the wait, held files:", held());
  expect(held()).toBeGreaterThan(0);
});

test("PROBE plain, without the wait", async ({ page, makeUser }) => {
  const user = await makeUser("is set up");
  await sendPassword(page, user);
  await enterAndSend(page, codeOf(user));
  await expectSignedIn(page, user);
});

test("PROBE plain, with the wait", async ({ page, makeUser }) => {
  const user = await makeUser("is set up");
  await sendPassword(page, user);
  await expect(codeField(page)).toBeVisible();
  await page.waitForLoadState("load");
  await enterAndSend(page, codeOf(user));
  await expectSignedIn(page, user);
});
