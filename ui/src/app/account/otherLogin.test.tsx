import { act, cleanup, screen } from "@testing-library/react";
import {
  afterEach,
  beforeAll,
  beforeEach,
  describe,
  expect,
  it,
  vi,
} from "vitest";
import type { AccountView } from "../../api/generated";
import { keys, READS } from "../../api/queryKeys";
import { endPageLock } from "../../session/lockedPage";
import {
  dropDeletionEnd,
  dropReturnPath,
  dropStartReason,
  keepDeletionEnd,
  readDeletionEnd,
} from "../../session/returnPath";
import {
  account,
  ACTIVE,
  asked,
  button,
  CANCEL,
  fake,
  LOST,
  openApp,
  PATH,
  PLANNED,
  pressButton,
  RUNNING,
  settle,
  startAccount,
  untilOn,
} from "../../test/fakeAccount";
import { openPath } from "../browserPage";
import { loadShell } from "../shell/loadShell";
import { meQuery } from "../startQueries";
import { accountQuery, keepAccount } from "./accountCalls";
import { endOf } from "./lostAnswer";

// All tabs have one login. Person B logs in at the login address in another tab, so no message comes, and this
// tab hears of it only in an answer of the service.

vi.mock("../browserPage", { spy: true });

const A = { loginMark: "TEST-mark-a" };
const B = { loginMark: "TEST-mark-b" };
const ME = READS["/api/me"];
const DAY = "Your account is deleted on 08.01.1970.";
const RUNS = "The deletion runs. It cannot be stopped.";
const STOP = "Cancel the deletion";
const NO_ANSWER = "The app got no answer.";
const CANCELLED = "The deletion is cancelled. Your account stays.";
const OWN = { level: 3, name: "Delete my account" };
/** The page tries a question without an answer again, after 1 and after 2 seconds. */
const SLOW = { timeout: 10_000 };

beforeAll(async () => {
  await loadShell();
  await import("./account");
});

beforeEach(() => {
  startAccount();
  dropDeletionEnd();
  vi.stubGlobal("scrollTo", vi.fn());
  vi.mocked(openPath).mockReset().mockReturnValue(undefined);
});

afterEach(() => {
  cleanup();
  act(endPageLock);
  dropReturnPath();
  dropStartReason();
  dropDeletionEnd();
});

/** Without the live regions: they keep what was read out before. */
function pageText(): string {
  return screen.getByRole("main").textContent;
}

/** The answer of the service that names the login, for example after a poll. */
async function hearLogin(): Promise<void> {
  await act(() => fake.client.invalidateQueries({ queryKey: ME }));
  await settle();
}

type Router = Awaited<ReturnType<typeof openApp>>;

async function go(router: Router, path: string): Promise<void> {
  await act(() => router.navigate(path));
  await settle();
}

/** Person A has looked at P27 and stands on P22 now. Then the page hears of person B, who opens P27. */
async function changePerson(
  view: object,
  sentence: string,
  next: Promise<object>,
): Promise<void> {
  account("CLOSING", view, A);
  const router = await openApp();
  await screen.findByText(sentence);
  await go(router, "/settings");
  expect(screen.queryByText(sentence)).toBeNull();
  account("LOCKED", next, B);
  await hearLogin();
  await go(router, PATH);
}

describe("another person opens the page of the account in the old tab", () => {
  it.each([
    ["planned", PLANNED, DAY],
    ["running", RUNNING, RUNS],
  ])(
    "and reads nothing of the first account, whose deletion is %s",
    async (_name, view, sentence) => {
      const next = Promise.withResolvers<object>();
      await changePerson(view, sentence, next.promise);
      // The service has not answered about the account of B yet.
      expect.soft(pageText()).not.toContain(sentence);
      expect.soft(readDeletionEnd()).toBeNull();
      next.resolve(ACTIVE);
      await screen.findByRole("heading", OWN);
      fake.answers["GET /api/me"] = { appState: "ANONYMOUS", roles: [] };
      await hearLogin();
      await screen.findByText("Your login ended.");
      expect(pageText()).not.toContain("Your account is deleted.");
    },
  );

  it("and the page that shows the first account asks again", async () => {
    account("CLOSING", PLANNED, A);
    await openApp();
    await screen.findByText(DAY);
    fake.client.setQueryData(keys.jobs(), "CANARY-job");
    account("LOCKED", ACTIVE, B);
    await hearLogin();
    await screen.findByRole("heading", OWN);
    expect(pageText()).not.toContain(DAY);
    expect(fake.client.getQueryData(keys.jobs())).toBeUndefined();
  });
});

describe("the request of the first person", () => {
  it.each([
    ["CANCEL", ACTIVE],
    ["CANCEL", RUNNING],
    ["DELETION", ACTIVE],
  ] as const)(
    "%s gets no end from the account of another login",
    async (step, view) => {
      account("LOCKED", view, A);
      await fake.client.query(meQuery);
      keepDeletionEnd("UNKNOWN", A.loginMark);
      account("LOCKED", view, B);
      const end = await endOf(
        fake.client,
        { step, loginMark: A.loginMark },
        view as AccountView,
      );
      expect(end).toBe("OTHER_LOGIN");
      expect(readDeletionEnd()).toBe("UNKNOWN");
    },
  );

  it("brings no account into the page of another login", async () => {
    account("LOCKED", ACTIVE, B);
    await fake.client.query(meQuery);
    const planned = PLANNED as AccountView;
    const isKept = await keepAccount(fake.client, planned, A.loginMark);
    expect(isKept).toBe(false);
    expect(fake.client.getQueryData(accountQuery.queryKey)).toBeUndefined();
  });

  it("is answered late: nobody else reads that it is cancelled", async () => {
    const answer = Promise.withResolvers<object>();
    account("CLOSING", PLANNED, A);
    fake.answers[CANCEL] = answer.promise;
    await openApp();
    await screen.findByRole("button", { name: STOP });
    await untilOn(STOP);
    pressButton(STOP);
    await settle();
    expect(asked()).toEqual([CANCEL]);
    account("LOCKED", ACTIVE, B);
    await hearLogin();
    answer.resolve(ACTIVE);
    await settle();
    await screen.findByRole("heading", OWN);
    expect(pageText()).not.toContain(CANCELLED);
  });
});

it("an older answer about the login does not take the note of a running deletion away for long", async () => {
  account("LOCKED", RUNNING, A);
  await openApp();
  await screen.findByText(RUNS);
  await settle();
  expect(readDeletionEnd()).toBeNull();
  account("CLOSING", RUNNING, A);
  await hearLogin();
  expect(readDeletionEnd()).toBe("RUNS");
});

describe("after a lost cancel, nobody says whose login it is", () => {
  beforeEach(async () => {
    account("CLOSING", PLANNED, A);
    fake.answers[CANCEL] = () => {
      fake.answers["GET /api/account"] = LOST;
      return LOST;
    };
    await openApp();
    await screen.findByRole("button", { name: STOP });
    await untilOn(STOP);
    pressButton(STOP);
    await screen.findByText(NO_ANSWER);
    await settle();
    fake.answers["GET /api/account"] = ACTIVE;
    fake.answers["GET /api/me"] = LOST;
  });

  /** All tries are over. */
  async function untilSilent(): Promise<void> {
    await vi.waitFor(() => {
      expect(fake.client.getQueryState(ME)?.fetchStatus).toBe("idle");
      expect(fake.client.getQueryState(ME)?.status).toBe("error");
    }, SLOW);
    await settle();
  }

  it("Look again: the page still says it, and can look once more", async () => {
    pressButton("Look again");
    await settle();
    await untilSilent();
    expect(pageText()).toContain(NO_ANSWER);
    await vi.waitFor(() => {
      expect(button("Look again").getAttribute("aria-disabled")).toBeNull();
    }, SLOW);
    account("LOCKED", ACTIVE, A);
    pressButton("Look again");
    await screen.findByText(CANCELLED);
  }, 20_000);

  it("a poll: the next answer about the login is enough", async () => {
    await act(() => fake.client.invalidateQueries());
    await untilSilent();
    account("LOCKED", ACTIVE, A);
    await hearLogin();
    await screen.findByText(CANCELLED);
  }, 20_000);
});
