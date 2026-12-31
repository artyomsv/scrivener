import type { Locator, Page } from "@playwright/test";
import { expect, test } from "../../fixtures/listeners.ts";
import { VaultPaths } from "../../fixtures/vaultPaths.ts";
import { openRename } from "../documents/documentList.ts";
import { openDocuments, UploadService } from "../documents/documents.ts";
import { codeField, enterTestCode } from "../unlock/unlock.ts";
import { comeBack, expectNowhere, OpenVault, warning } from "./lock.ts";

// The time between a new unlock and the answer of GET /api/me (part 08, section 4). The old end passes in it.
// From 2 seconds before the old end, the clock of the page moves only when the test says so. So a slow machine
// cannot let the old end or the 5 seconds pass too early, and no test waits for real time.

const TAGS = { tag: ["@pr", "@no-repeat", "@FR-06"] };
const NAME = "TEST-Brief";
/** The page waits so long for the ends of the new session. */
const LONGEST_WAIT = 5_000;

/** The person comes back so long before the end. A slow machine has this time for the form. */
const TIME_FOR_THE_FORM = 60;
/** The unlock comes so long before the old end. */
const BEFORE_THE_END = 2_000;

interface Unlocked {
  field: Locator;
  oldEnd: number;
  /** When the page had heard the "yes" at the latest, on its own clock. */
  openedAt: number;
  /** GET /api/me and the polls answer only after it. */
  answer: () => void;
}

const timeOf = (page: Page) => page.evaluate(() => Date.now());

/** One millisecond, because a part of the page waits for a timer of 0 ms before it shows something new. */
const tick = (page: Page) => page.clock.runFor(1);

/** The clock of the page goes to this time, and the page shows what it makes of it. */
async function goTo(page: Page, time: number): Promise<void> {
  await page.clock.runFor(time - (await timeOf(page)));
  for (let turn = 0; turn < 10; turn += 1) await tick(page);
}

/** For something that comes without a wait of the page. Its clock moves by less than half a second. */
async function soon(page: Page, isThere: () => unknown): Promise<void> {
  await expect
    .poll(
      async () => {
        await tick(page);
        return isThere();
      },
      { timeout: 20_000, intervals: [50] },
    )
    .toBe(true);
}

/**
 * Only this answer comes from the real service. Its "Date" has full seconds, and it was on its way for some
 * time. So the page would think that the old end comes later: by more than one second on a slow machine.
 */
async function useOnlyTheClockOfThePage(page: Page): Promise<void> {
  let calls = 0;
  // Planted: each later answer goes to the page in the moment when the browser of the test begins to end.
  const { request } = page.context();
  const begins = Promise.withResolvers<undefined>();
  const drop = request.dispose.bind(request);
  request.dispose = async (options) => {
    console.log(`TEST calls of the settings: ${String(calls)}`);
    await drop(options);
    begins.resolve(undefined);
    await new Promise((resolve) => setTimeout(resolve, 200));
  };
  await page.route("**/api/public-config", async (route) => {
    const response = await route.fetch();
    calls += 1;
    if (calls > 1) await begins.promise;
    const headers = response.headers();
    delete headers["date"];
    await route.fulfill({ response, headers });
  });
}

/** A name is typed, and 2 seconds before the old end the service makes a new session. */
async function unlockLate(page: Page): Promise<Unlocked> {
  await page.clock.install();
  const paths = new VaultPaths();
  paths.save("ACTIVE");
  await paths.start(page);
  const service = new UploadService();
  await service.start(page);
  const vault = new OpenVault();
  vault.facts = { loginMark: service.loginMark };
  await vault.start(page);
  await useOnlyTheClockOfThePage(page);
  await openDocuments(page);
  const panel = await openRename(page, NAME);
  const field = panel.getByRole("textbox", { name: /^Name/ });
  await field.fill("CANARY-typed");
  await expect.poll(() => vault.activities).toBeGreaterThan(0);

  vault.locksAtEnd = true;
  vault.endIn(TIME_FOR_THE_FORM, TIME_FOR_THE_FORM);
  const oldEnd = Date.parse(vault.idleEnd ?? "");
  await comeBack(page);
  await warning(page, "Your session ends soon")
    .getByRole("button", { name: "Unlock again now", exact: true })
    .click();
  await expect(codeField(page)).toBeVisible();

  // Near the end the page asks once more. This question must not be the one after the unlock.
  const lastQuestion = page.waitForResponse("**/api/me");
  await page.clock.pauseAt(oldEnd - BEFORE_THE_END);
  await lastQuestion;
  vault.pass((oldEnd - BEFORE_THE_END - vault.now()) / 1000);

  const hold = Promise.withResolvers<undefined>();
  let isOpened = false;
  let isAsked = false;
  await page
    .context()
    .route("**/api/vault/checks/*/unlock-key", async (route) => {
      vault.questions = hold.promise;
      vault.endIn(900);
      isOpened = true;
      await route.fallback();
    });
  page.on("request", (request) => {
    if (isOpened && request.url().endsWith("/api/me")) isAsked = true;
  });
  await enterTestCode(codeField(page));
  await soon(page, () => isAsked);
  const openedAt = await timeOf(page);
  expect(openedAt).toBeLessThan(oldEnd - 1_000);
  return {
    field,
    oldEnd,
    openedAt,
    answer: () => {
      hold.resolve(undefined);
    },
  };
}

/** The clock runs again: a text for a screen reader goes away after some seconds. */
async function expectLocked(page: Page): Promise<void> {
  await page.clock.resume();
  await expect(page).toHaveURL(/\/unlock$/);
  await expect(page.getByRole("textbox", { name: /^Name/ })).toHaveCount(0);
  await expectNowhere(page, NAME);
}

/**
 * The calls that wait have no page any more. The page can also ask for its settings again, and the answer of
 * the real service then comes after the end of the test: "Fetch response has been disposed", once in 50 runs.
 */
async function end(page: Page, answer: () => void): Promise<void> {
  answer();
  await page.unrouteAll({ behavior: "ignoreErrors" });
  await page.context().unrouteAll({ behavior: "ignoreErrors" });
}

test(
  "the page and its input stay when the old end passes before the answer of /api/me",
  TAGS,
  async ({ page }) => {
    test.setTimeout(60_000);
    const { field, oldEnd, answer } = await unlockLate(page);
    await goTo(page, oldEnd + 1_000);
    await expect(page.getByRole("alertdialog")).toHaveCount(0);
    await expect(field).toHaveValue("CANARY-typed");
    await expect(page).toHaveURL(/\/documents$/);

    answer();
    const banner = page.getByRole("banner");
    await soon(page, async () =>
      (await banner.innerText()).includes(
        "Locks in 15 minutes if you do nothing",
      ),
    );
    await goTo(page, oldEnd + LONGEST_WAIT + 1_000);
    await expect(field).toHaveValue("CANARY-typed");
    await expect(page).toHaveURL(/\/documents$/);
    await end(page, answer);
  },
);

test(
  "the page locks 5 seconds after the new unlock when /api/me never answers",
  TAGS,
  async ({ page }) => {
    test.setTimeout(60_000);
    const { field, openedAt, answer } = await unlockLate(page);
    await goTo(page, openedAt + LONGEST_WAIT - 500);
    await expect(field).toHaveValue("CANARY-typed");
    await goTo(page, openedAt + LONGEST_WAIT);
    await expect(field).toHaveCount(0);
    await expectLocked(page);
    await end(page, answer);
  },
);

test(
  "a lock from another tab empties the page at once, also between a new unlock and the answer of /api/me",
  TAGS,
  async ({ page }) => {
    test.setTimeout(60_000);
    const { field, openedAt, oldEnd, answer } = await unlockLate(page);
    await goTo(page, oldEnd + 100);
    await expect(field).toHaveValue("CANARY-typed");
    // The message that "Lock now" of another tab sends.
    await page.evaluate(() => {
      const otherTab = new BroadcastChannel("docvault");
      otherTab.postMessage({ type: "locked" });
      otherTab.close();
    });
    await soon(page, async () => (await field.count()) === 0);
    expect(await timeOf(page)).toBeLessThan(oldEnd + 1_000);
    // The service still says that the vault is open. The lock wins.
    answer();
    await goTo(page, openedAt + LONGEST_WAIT + 1_000);
    await expect(field).toHaveCount(0);
    await expectLocked(page);
    await end(page, answer);
  },
);
