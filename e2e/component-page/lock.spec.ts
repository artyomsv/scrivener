import type { BrowserContext, Locator, Page } from "@playwright/test";
import { keptBy } from "../fixtures/codeSearch.ts";
import { expect, test } from "../fixtures/listeners.ts";
import { PAGE, shownChoice } from "./page.ts";

// T-UIX-03 and T-UIX-04 with the sample "#lock": two real tabs hold a marker, and the answers come from
// this file. The full run opens it in the other two browsers too.

const TAGS = { tag: ["@no-repeat", "@NFR-67"] };
const MARKER = "CANARY-";
/** T-UIX-03: the time from the lock to the empty page. */
const IN_TIME = { timeout: 1_000, intervals: [50] };
const LATE_ID = "00000000-0000-4000-8000-000000000001";

interface TestWindow {
  testCache: () => string;
  testFiles: Set<string>;
  testIsLateOver?: true;
}

class Service {
  readonly locks: unknown[] = [];
  readonly late = Promise.withResolvers<undefined>();
  readonly lockAnswer = Promise.withResolvers<undefined>();
  appState = "OPEN";
  vaultReads = 0;

  async start(context: BrowserContext): Promise<void> {
    await context.route("**/api/me", (route) =>
      route.fulfill({
        json: { appState: this.appState, roles: [], version: "TEST-0.0.1" },
      }),
    );
    await context.route("**/api/documents/*", async (route) => {
      const id = new URL(route.request().url()).pathname.split("/").at(-1);
      if (id === LATE_ID) await this.late.promise;
      // The lock has stopped the late call, and then nobody takes the answer.
      await route
        .fulfill({ json: { title: `${MARKER}${id ?? ""}` } })
        .catch(() => undefined);
    });
    await context.route("**/api/vault", (route) => {
      this.vaultReads += 1;
      const name = this.appState === "OPEN" ? `${MARKER}vault` : "TEST-locked";
      return route.fulfill({ json: { name } });
    });
    await context.route("**/api/vault/lock", async (route) => {
      this.locks.push(route.request().postDataJSON());
      await this.lockAnswer.promise;
      this.appState = "LOCKED";
      await route.fulfill({ status: 204 });
    });
    // The living addresses of files, because no page can ask the browser for them.
    await context.addInitScript(() => {
      const files = new Set<string>();
      Object.assign(window, { testFiles: files });
      const make = URL.createObjectURL.bind(URL);
      const drop = URL.revokeObjectURL.bind(URL);
      URL.createObjectURL = (file) => {
        const url = make(file);
        files.add(url);
        return url;
      };
      URL.revokeObjectURL = (url) => {
        files.delete(url);
        drop(url);
      };
    });
  }
}

/** The places of a tab that hold the marker. */
async function placesOf(page: Page): Promise<string[]> {
  const { cache, files } = await page.evaluate(() => {
    const { testCache, testFiles } = window as unknown as TestWindow;
    return { cache: testCache(), files: testFiles.size };
  });
  const places: Record<string, readonly string[]> = {
    ...(await keptBy(page)),
    page: [await page.content()],
    "query cache": [cache],
    file: files > 0 ? [MARKER] : [],
  };
  return Object.entries(places)
    .filter(([, texts]) =>
      texts.some((text) => text.includes(MARKER) || text === "ANY"),
    )
    .map(([place]) => place)
    .sort();
}

function recordOf(page: Page): Locator {
  return page.getByRole("paragraph").filter({ hasText: MARKER });
}

async function openRecord(page: Page): Promise<void> {
  await page.goto(`${PAGE}#lock`);
  await expect(recordOf(page)).toBeVisible();
  await expect(page.getByRole("img", { name: "TEST page" })).toBeVisible();
}

test(
  "T-UIX-03 T-UIX-04 Lock now empties both tabs within 1 second, before the server answers",
  TAGS,
  async ({ page, context }) => {
    const service = new Service();
    await service.start(context);
    const second = await context.newPage();
    await openRecord(second);
    await second.getByRole("button", { name: "Open the record" }).click();
    await expect(second.getByRole("dialog")).toContainText(MARKER);
    await openRecord(page);
    // Also proves that the search finds the marker where it is, and nowhere else (T-UIX-04).
    for (const tab of [page, second]) {
      expect(await placesOf(tab)).toEqual(["file", "page", "query cache"]);
    }
    const lateCall = page.waitForRequest(`**/api/documents/${LATE_ID}`);
    await page.getByRole("button", { name: "Read a late record" }).click();
    await lateCall;

    await page.getByRole("button", { name: "Lock now" }).click();
    await Promise.all(
      [page, second].map((tab) =>
        expect.poll(() => placesOf(tab), IN_TIME).toEqual([]),
      ),
    );
    // The server has not answered yet, and only the tab with the click has called it.
    expect(service.locks).toEqual([{ scope: "THIS" }]);
    for (const tab of [page, second]) {
      await expect(tab.getByRole("heading", { level: 1 })).toHaveText(
        "TEST locked",
      );
      await expect(tab.getByRole("dialog")).toHaveCount(0);
    }

    service.late.resolve(undefined);
    service.lockAnswer.resolve(undefined);
    // The lock has stopped the late call. If not, this waits until its answer is there.
    await expect
      .poll(() =>
        page.evaluate(
          () => (window as unknown as TestWindow).testIsLateOver ?? false,
        ),
      )
      .toBe(true);
    for (const tab of [page, second]) expect(await placesOf(tab)).toEqual([]);
  },
);

test(
  "T-UIX-03 a page that stays at a lock shows no name of the vault, also before the server answers",
  TAGS,
  async ({ page, context }) => {
    const service = new Service();
    await service.start(context);
    const second = await context.newPage();
    for (const tab of [page, second]) {
      await tab.goto(`${PAGE}#lock-stays`);
      await expect(recordOf(tab)).toBeVisible();
      expect(await placesOf(tab)).toEqual(["page", "query cache"]);
    }
    const calls = service.vaultReads;
    await page.getByRole("button", { name: "Lock now" }).click();
    for (const tab of [page, second]) {
      await expect.poll(() => placesOf(tab), IN_TIME).toEqual([]);
      await expect(tab.getByRole("heading", { level: 1 })).toHaveText(
        "TEST vault",
      );
    }
    // The service would still give the name, so nobody asks for it.
    expect(service.vaultReads).toBe(calls);
    service.lockAnswer.resolve(undefined);
    for (const tab of [page, second]) {
      await expect(tab.getByRole("main")).toContainText("TEST-locked");
      expect(await placesOf(tab)).toEqual([]);
    }
  },
);

test(
  "T-UIX-03 a page that the browser keeps for Back holds nothing, and Back asks the server again",
  TAGS,
  async ({ page, context }) => {
    const service = new Service();
    await service.start(context);
    await openRecord(page);
    // What the browser sends when it keeps the page. Chromium never keeps a page that Playwright drives
    // (its notRestoredReasons say "masked"), so the test sends the two events itself.
    await page.evaluate(() => {
      window.dispatchEvent(
        new PageTransitionEvent("pagehide", { persisted: true }),
      );
    });
    expect(await placesOf(page)).toEqual([]);
    service.appState = "LOCKED";
    await page.evaluate(() => {
      window.dispatchEvent(
        new PageTransitionEvent("pageshow", { persisted: true }),
      );
    });
    await expect(page.getByRole("heading", { level: 1 })).toHaveText(
      "TEST locked",
    );
    expect(await placesOf(page)).toEqual([]);
  },
);

test(
  "T-UIX-03 the button Back shows nothing of an open vault after a lock",
  TAGS,
  async ({ page, context }) => {
    const service = new Service();
    await service.start(context);
    await openRecord(page);
    await page.goto("/?TEST");
    // WebKit says "loaded" before the page has its texts. "Back" would then stop these files, and WebKit
    // writes an error for each stopped import.
    await expect(shownChoice(page)).toBeVisible();
    service.appState = "LOCKED";
    await page.goBack();
    await expect(page.getByRole("heading", { level: 1 })).toHaveText(
      "TEST locked",
    );
    expect(await placesOf(page)).toEqual([]);
  },
);
