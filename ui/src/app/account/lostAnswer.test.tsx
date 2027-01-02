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
import { endPageLock } from "../../session/lockedPage";
import {
  dropDeletionEnd,
  dropReturnPath,
  dropStartReason,
  keepDeletionEnd,
  keepNewLogin,
  readDeletionEnd,
} from "../../session/returnPath";
import {
  account,
  ACTIVE,
  ASK,
  asked,
  CANCEL,
  fake,
  LOST,
  openApp,
  PLANNED,
  pressButton,
  refusal,
  RUNNING,
  settle,
  startAccount,
  typeWord,
  untilOn,
} from "../../test/fakeAccount";
import { openPath } from "../browserPage";
import { loadShell } from "../shell/loadShell";

// What was sent, and what a later answer says about it: "Look again", a poll, another login, and no answer at all.

vi.mock("../browserPage", { spy: true });

const A = { loginMark: "TEST-mark-a" };
const B = { loginMark: "TEST-mark-b" };
const STOP = "Cancel the deletion";
const LATER = "Delete my account in 7 days";
const NO_ANSWER = "The app got no answer.";
const NOT_SENT = "Nothing was sent.";
const STILL_THERE = "Your account is still there.";
const CANCELLED = "The deletion is cancelled. Your account stays.";
const TOO_LATE = "The deletion started before you cancelled it.";
const ENDED = "Your login ended.";
const MINUTE = 60_000;
/** The page tries a question without an answer again, after 1 and after 2 seconds. */
const SLOW = { timeout: 6_000 };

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
  vi.useRealTimers();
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

function endLogin(): void {
  fake.answers["GET /api/me"] = { appState: "ANONYMOUS", roles: [] };
  fake.answers["GET /api/account"] = refusal("login_required", 401);
}

/** From now on, nobody can say what the account is. */
function loseAll(): string {
  fake.answers["GET /api/account"] = LOST;
  return LOST;
}

/** What a poll does when it hears something new. */
async function poll(): Promise<void> {
  await act(() => fake.client.invalidateQueries());
  await settle();
}

async function look(): Promise<void> {
  pressButton("Look again");
  await settle();
}

const WAYS = { "Look again": look, "a poll": poll };
const EACH_WAY = Object.keys(WAYS) as (keyof typeof WAYS)[];

async function pressCancel(): Promise<void> {
  account("CLOSING", PLANNED, A);
  await openApp();
  await screen.findByRole("button", { name: STOP });
  await untilOn(STOP);
}

async function loseCancel(): Promise<void> {
  fake.answers[CANCEL] = loseAll;
  await pressCancel();
  pressButton(STOP);
  await screen.findByText(NO_ANSWER);
  expect(readDeletionEnd()).toBe("UNKNOWN");
}

async function typeDeletion(): Promise<void> {
  account("LOCKED", ACTIVE, A);
  keepNewLogin("ASKED");
  await openApp();
  await screen.findByRole("textbox", { name: "Type DELETE to confirm" });
  typeWord("DELETE");
  await untilOn(LATER);
}

describe("another person logs in after a lost answer", () => {
  it.each(EACH_WAY)(
    "%s does not say that the deletion of the first person is cancelled",
    async (way) => {
      await loseCancel();
      account("LOCKED", ACTIVE, B);
      await WAYS[way]();
      await screen.findByRole("heading", {
        level: 3,
        name: "Delete my account",
      });
      expect.soft(pageText()).not.toContain(CANCELLED);
      expect.soft(pageText()).not.toContain(NO_ANSWER);
      expect(readDeletionEnd()).toBeNull();
    },
  );

  it.each(EACH_WAY)(
    "%s does not say that a cancel came too late",
    async (way) => {
      await loseCancel();
      account("CLOSING", RUNNING, B);
      await WAYS[way]();
      await screen.findByText("The deletion runs. It cannot be stopped.");
      expect(pageText()).not.toContain(TOO_LATE);
    },
  );

  it.each(EACH_WAY)(
    "%s does not say that the account is still there",
    async (way) => {
      fake.answers[ASK] = loseAll;
      await typeDeletion();
      pressButton(LATER);
      await screen.findByText(NO_ANSWER);
      account("LOCKED", ACTIVE, B);
      await WAYS[way]();
      await screen.findByRole("heading", {
        level: 3,
        name: "Delete my account",
      });
      expect.soft(pageText()).not.toContain(STILL_THERE);
      expect(pageText()).not.toContain(NO_ANSWER);
    },
  );

  it("and the message about the first one goes", async () => {
    fake.answers[CANCEL] = () => {
      account("LOCKED", ACTIVE, A);
      return ACTIVE;
    };
    await pressCancel();
    pressButton(STOP);
    await screen.findByText(CANCELLED);
    await settle();
    expect(pageText()).toContain(CANCELLED);
    account("LOCKED", ACTIVE, B);
    await poll();
    expect(pageText()).not.toContain(CANCELLED);
  });

  it("in this tab, by a new page: the note of the first one goes", async () => {
    keepDeletionEnd("UNKNOWN", A.loginMark);
    account("LOCKED", ACTIVE, B);
    await openApp();
    await screen.findByRole("heading", { level: 3, name: "Delete my account" });
    expect(readDeletionEnd()).toBeNull();
  });
});

describe("a poll after a lost cancel", () => {
  it("says PLANNED: then an end of the login is only that", async () => {
    await loseCancel();
    account("CLOSING", PLANNED, A);
    await poll();
    expect.soft(readDeletionEnd()).toBeNull();
    expect.soft(pageText()).not.toContain(NO_ANSWER);
    endLogin();
    await poll();
    await screen.findByText(ENDED);
  });

  it("says RUNNING: the page says at once that it was too late", async () => {
    await loseCancel();
    account("CLOSING", RUNNING, A);
    await poll();
    await screen.findByText(TOO_LATE);
    expect(screen.queryByRole("button", { name: "Look again" })).toBeNull();
    expect(readDeletionEnd()).toBe("RUNS");
    expect(asked()).toEqual([CANCEL]);
  });
});

describe("the account is still there after a lost deletion", () => {
  it.each([
    [4, "Your account is possibly deleted."],
    [6, ENDED],
  ])(
    "%s minutes later, the end of the login says: %s",
    async (minutes, sentence) => {
      account("LOCKED", ACTIVE, A);
      await openApp();
      await screen.findByRole("heading", {
        level: 3,
        name: "Delete my account",
      });
      keepDeletionEnd("UNKNOWN", A.loginMark);
      vi.useFakeTimers({ toFake: ["Date"] });
      vi.setSystemTime(Date.now() + minutes * MINUTE);
      await poll();
      endLogin();
      await poll();
      await screen.findByText(sentence);
    },
  );
});

describe("the connection is gone", () => {
  it("before the cancel: nothing was sent", async () => {
    await pressCancel();
    fake.answers["GET /api/me"] = LOST;
    pressButton(STOP);
    await screen.findByText(NOT_SENT, undefined, SLOW);
    expect(pageText()).not.toContain(NO_ANSWER);
    expect(asked()).toEqual([]);
    expect(readDeletionEnd()).toBeNull();
  }, 10_000);

  it("before the deletion: nothing was sent", async () => {
    await typeDeletion();
    fake.answers["GET /api/me"] = LOST;
    pressButton(LATER);
    await screen.findByText(NOT_SENT, undefined, SLOW);
    expect(asked()).toEqual([]);
    expect(readDeletionEnd()).toBeNull();
  }, 10_000);

  it("after the cancel went out: nobody knows it", async () => {
    await loseCancel();
    expect(pageText()).not.toContain(NOT_SENT);
    expect(asked()).toEqual([CANCEL]);
  });

  it("after the deletion went out: nobody knows it", async () => {
    fake.answers[ASK] = loseAll;
    await typeDeletion();
    pressButton(LATER);
    await screen.findByText(NO_ANSWER);
    expect(pageText()).not.toContain(NOT_SENT);
    expect(asked()).toEqual([ASK]);
  });
});
