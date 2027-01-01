import type { Locator, Page, Route } from "@playwright/test";
import { holdActivityCall } from "../../fixtures/lateActivity.ts";
import { expect, expectRefusal, test } from "../../fixtures/listeners.ts";
import { openRename } from "../documents/documentList.ts";
import { openDocuments, UploadService } from "../documents/documents.ts";
import { comeBack, expectNowhere, openDocument, OpenVault } from "./lock.ts";
import { toldUntilNow, watchTab } from "./twoTabs.ts";

// One tab has just unlocked again, and the answer for a second tab still belongs to the old session (part 08,
// section 4). The clock of both tabs moves only when the test says so. So no test waits for real time, and a slow
// machine changes no result.

const TAGS = { tag: ["@pr", "@no-repeat", "@FR-06", "@NFR-67"] };
/** As in ui/src/app/vaultQuestion.ts. */
const WAIT = 300;
const LONGEST = 800;
const NAME = "TEST-Brief";
const TYPED = "CANARY-typed";

/** What the second tab gets while the browser still sends its old cookie. */
interface SecondTab {
  tab: Page;
  /** The browser has the cookie of the new session now. */
  takeNewCookie: () => void;
  /** GET /api/me has no answer for this tab. */
  silence: () => void;
  /** How often this tab asked GET /api/me. */
  questions: () => number;
}

interface TwoTabs extends SecondTab {
  page: Page;
  field: Locator;
  vault: OpenVault;
}

/** One millisecond: a part of the page waits for a timer of 0 ms before it shows something new. */
const tick = (page: Page) => page.clock.runFor(1);

/** For something that comes without a wait of the page. */
async function soon(page: Page, isThere: () => unknown): Promise<void> {
  await expect.poll(isThere, { timeout: 20_000, intervals: [50] }).toBe(true);
  await tick(page);
}

const LOCKED = { appState: "LOCKED", roles: [], version: "TEST-0.0.1" };

async function openSecond(page: Page): Promise<SecondTab> {
  const tab = await page.context().newPage();
  let hasOldCookie = false;
  let isSilent = false;
  let questions = 0;
  const silence = Promise.withResolvers<undefined>();
  await openDocument(tab);
  const answer = (route: Route, more: object) =>
    hasOldCookie
      ? route.fulfill({ json: { ...LOCKED, ...more } })
      : route.fallback();
  await tab.route("**/api/me", async (route) => {
    questions += 1;
    if (isSilent) await silence.promise;
    await answer(route, {});
  });
  await tab.route(/\/api\/changes(?:\?|$)/, (route) =>
    answer(route, { cursor: "TEST-1", reset: false, items: [] }),
  );
  hasOldCookie = true;
  return {
    tab,
    takeNewCookie: () => {
      hasOldCookie = false;
    },
    silence: () => {
      isSilent = true;
    },
    questions: () => questions,
  };
}

/** The first tab has an open form with a typed name, and the second one an open document. */
async function openTwoTabs(page: Page): Promise<TwoTabs> {
  await page.context().clock.install();
  await new UploadService().start(page);
  const vault = new OpenVault();
  await vault.start(page);
  const second = await openSecond(page);
  await openDocuments(page);
  const panel = await openRename(page, NAME);
  const field = panel.getByRole("textbox", { name: /^Name/ });
  await field.fill(TYPED);
  await page.clock.pauseAt((await page.evaluate(() => Date.now())) + 1_000);
  await watchTab(page);
  return { ...second, page, field, vault };
}

const isLocked = (tab: Page) => new URL(tab.url()).pathname === "/unlock";

/** The second tab is empty at once, and the first one does not know it. */
async function expectOnlySecondLocked({ tab, page, field }: TwoTabs) {
  await soon(page, () => isLocked(tab));
  await expect(
    tab.getByRole("heading", { level: 1, name: "Document" }),
  ).toHaveCount(0);
  await expect(field).toHaveValue(TYPED);
}

async function expectBothOpen({ tab, page, field }: TwoTabs): Promise<void> {
  await expect(
    tab.getByRole("heading", { level: 1, name: "Document" }),
  ).toBeVisible();
  await expect(page).toHaveURL(/\/documents$/);
  await expect(field).toHaveValue(TYPED);
}

async function expectBothLocked({ tab, page, field }: TwoTabs): Promise<void> {
  await soon(page, () => isLocked(tab) && isLocked(page));
  await expect(field).toHaveCount(0);
  await page.clock.resume();
  await expectNowhere(page, "TEST-Brief");
}

/** The pages leave first. Else one of them asks the real service when the prepared answers are gone. */
async function end({ tab, page }: TwoTabs): Promise<void> {
  for (const each of [tab, page]) await each.goto("about:blank");
  await tab.unrouteAll({ behavior: "ignoreErrors" });
  await page.context().unrouteAll({ behavior: "ignoreErrors" });
}

/** Two of the ways in which the second tab hears "locked". */
const WAYS = [
  {
    way: "a poll",
    refuse: async ({ tab }: TwoTabs) => {
      await comeBack(tab);
    },
  },
  {
    way: "an activity call",
    refuse: async ({ tab }: TwoTabs) => {
      let isAsked = false;
      tab.on("request", (request) => {
        if (request.url().endsWith("/api/vault/activity")) isAsked = true;
      });
      // The event of the wheel comes some time after the call of the test, and then the page waits for 0 ms.
      const refuse = await holdActivityCall(tab, async () => {
        await expect
          .poll(async () => {
            await tick(tab);
            return isAsked;
          })
          .toBe(true);
      });
      expectRefusal(tab, { path: /^\/api\/vault\/activity$/, status: 423 });
      await refuse();
    },
  },
];

for (const { way, refuse } of WAYS) {
  test(
    `${way} with the old cookie just after a new unlock: the first tab keeps its input, and the second one opens again`,
    TAGS,
    async ({ page }) => {
      const tabs = await openTwoTabs(page);
      const before = tabs.questions();
      await refuse(tabs);
      await expectOnlySecondLocked(tabs);
      // The page asks at once for the new state, and the old cookie still says "locked".
      await expect.poll(tabs.questions).toBe(before + 1);
      await page.clock.runFor(WAIT - 50);
      expect(tabs.questions()).toBe(before + 1);
      expect(isLocked(tabs.tab)).toBe(true);

      tabs.takeNewCookie();
      await page.clock.runFor(50);
      await soon(page, () => !isLocked(tabs.tab));
      await page.clock.runFor(LONGEST);
      expect(await toldUntilNow(page, tabs.tab)).toEqual([]);
      await expectBothOpen(tabs);
      await end(tabs);
    },
  );
}

test(
  "T-UIX-03 a real lock from another device empties both tabs in less than 1 second",
  TAGS,
  async ({ page }) => {
    const tabs = await openTwoTabs(page);
    tabs.vault.end();
    await comeBack(tabs.tab);
    await expectOnlySecondLocked(tabs);
    // From here on only this much time passes for both tabs.
    await page.clock.runFor(LONGEST);
    await expectBothLocked(tabs);
    await end(tabs);
  },
);

test(
  "no answer to the question: the first tab is empty after the longest time and not later",
  TAGS,
  async ({ page }) => {
    const tabs = await openTwoTabs(page);
    tabs.silence();
    await comeBack(tabs.tab);
    await expectOnlySecondLocked(tabs);
    await page.clock.runFor(LONGEST - 50);
    expect(await toldUntilNow(page, tabs.tab)).toEqual([]);
    await expect(tabs.field).toHaveValue(TYPED);
    await page.clock.runFor(50);
    await expectBothLocked(tabs);
    await end(tabs);
  },
);

test(
  "Lock now in the second tab empties the first one without any wait",
  TAGS,
  async ({ page }) => {
    const tabs = await openTwoTabs(page);
    tabs.takeNewCookie();
    await tabs.tab.getByRole("button", { name: "Lock now" }).first().click();
    await expectBothLocked(tabs);
    await end(tabs);
  },
);

test(
  "a service that says open and locked in turn: both tabs lock, and none opens again and again",
  TAGS,
  async ({ page }) => {
    const tabs = await openTwoTabs(page);
    // Each poll says "locked", and each question says "open".
    for (const each of [page, tabs.tab]) {
      await each.route("**/api/me", (route) =>
        route.fulfill({
          json: {
            ...LOCKED,
            appState: "OPEN",
            idleEndsAt: new Date(Date.now() + 900_000).toISOString(),
            totalEndsAt: new Date(Date.now() + 3_600_000).toISOString(),
          },
        }),
      );
    }
    await comeBack(tabs.tab);
    await expectOnlySecondLocked(tabs);
    await page.clock.runFor(WAIT);
    await soon(page, () => !isLocked(tabs.tab));
    await expect(tabs.field).toHaveValue(TYPED);

    // The next poll of this tab. Now the page believes it.
    await comeBack(tabs.tab);
    await soon(page, () => isLocked(tabs.tab) && isLocked(page));
    for (let second = 0; second < 40; second += 1) {
      await page.clock.runFor(1_000);
      expect([tabs.tab, page].map(isLocked)).toEqual([true, true]);
    }
    await end(tabs);
  },
);
