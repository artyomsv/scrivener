import { type QueryClient, QueryObserver } from "@tanstack/react-query";
import { afterEach, beforeEach, expect, it, vi } from "vitest";
import { makeQueryClient } from "../api/queryClient";
import { keys } from "../api/queryKeys";
import { connectSession } from "../api/sessionPort";
import { endPageLock, lockedPage, setLockedPage } from "../session/lockedPage";
import { clearPage, lockPage } from "../session/lockPage";
import { openPeriod } from "../session/openPeriod";
import { tellTabs } from "../session/tabMessages";
import { lockAsTold } from "./lockAsTold";
import { meQuery } from "./startQueries";

vi.mock("../session/tabMessages", { spy: true });

/** As in vaultQuestion.ts and in part 08, section 4. */
const WAIT = 300;
const LONGEST = 800;

const ENDS = {
  idleEndsAt: "1970-01-01T00:15:00Z",
  totalEndsAt: "1970-01-01T01:00:00Z",
};

let client: QueryClient;
/** When GET /api/me was asked. */
let asked: number[];
/** What GET /api/me answers. */
let next: () => Promise<Response>;
let end: () => void;
let begin: number;

function user(appState: string, times: object = ENDS): () => Promise<Response> {
  return () =>
    Promise.resolve(
      Response.json({ appState, roles: [], version: "TEST", ...times }),
    );
}

const LOCKED = user("LOCKED", {});
const SILENT = () => new Promise<Response>(() => undefined);

async function pass(milliseconds: number): Promise<void> {
  await vi.advanceTimersByTimeAsync(milliseconds);
}

/** The cookie of this browser is the new one only after so many milliseconds. */
function changeCookieAfter(milliseconds: number): void {
  const change = performance.now() + milliseconds;
  next = () => (performance.now() < change ? LOCKED() : user("OPEN")());
}

function refuse(): void {
  begin = performance.now();
  asked = [];
  lockAsTold(client);
}

function isEmpty(): boolean {
  return client.getQueryData(keys.document("TEST")) === undefined;
}

beforeEach(async () => {
  vi.useFakeTimers();
  connectSession({ openPeriod });
  endPageLock();
  client = makeQueryClient();
  asked = [];
  next = user("OPEN");
  vi.stubGlobal("fetch", () => {
    asked.push(Math.round(performance.now() - begin));
    return next();
  });
  end = new QueryObserver(client, meQuery).subscribe(() => undefined);
  await pass(0);
  client.setQueryData(keys.document("TEST"), "CANARY-1");
  vi.mocked(tellTabs).mockClear();
});

afterEach(() => {
  end();
  endPageLock();
  vi.restoreAllMocks();
  vi.useRealTimers();
});

it("empties this page at once, and asks only when the browser can have the new cookie", async () => {
  changeCookieAfter(WAIT - 1);
  refuse();
  expect(lockedPage()).toEqual({ isLocked: true, isSure: true });
  expect(isEmpty()).toBe(true);
  await pass(WAIT - 1);
  expect(asked).toEqual([]);
  expect(lockedPage().isLocked).toBe(true);

  await pass(1);
  // The second one brings the new ends into the page.
  expect(asked).toEqual([WAIT, WAIT]);
  expect(lockedPage()).toEqual({ isLocked: false });
  expect(client.getQueryData(meQuery.queryKey)?.appState).toBe("OPEN");
  await pass(60_000);
  expect(tellTabs).not.toHaveBeenCalled();
});

const NOT_OPEN: [string, () => Promise<Response>][] = [
  ["LOCKED", LOCKED],
  ["OPEN without an end", user("OPEN", {})],
  // Another person has logged in and is in the set-up. The other tabs can still show the papers of this one.
  ["SETUP with an end", user("SETUP")],
  ["an error", () => Promise.resolve(new Response("", { status: 500 }))],
  ["no connection", () => Promise.reject(new TypeError("TEST"))],
];

it.each(NOT_OPEN)(
  "%s: the other tabs hear the lock directly after the answer",
  async (_name, answer) => {
    next = answer;
    refuse();
    await pass(WAIT - 1);
    expect(tellTabs).not.toHaveBeenCalled();
    await pass(1);
    expect(tellTabs).toHaveBeenCalledExactlyOnceWith("locked");
    await pass(60_000);
    expect(lockedPage().isLocked).toBe(true);
    expect(tellTabs).toHaveBeenCalledOnce();
  },
);

it("a page that was open stays strict when GET /api/me has written SETUP already", async () => {
  next = user("SETUP");
  begin = performance.now();
  asked = [];
  client.setQueryData(meQuery.queryKey, {
    appState: "SETUP",
    roles: [],
    version: "TEST",
    ...ENDS,
  });
  lockAsTold(client, { appState: "OPEN" });
  await pass(100);
  // A call that gets "vault_locked" in the meantime. It knows only the state of now.
  lockAsTold(client);
  await pass(WAIT);
  expect(tellTabs).toHaveBeenCalledExactlyOnceWith("locked");
});

/** Asks GET /api/me, so that the page is in the set-up, and then the question gets another answer. */
async function refuseInSetUp(answer: () => Promise<Response>): Promise<void> {
  next = user("SETUP");
  await client.refetchQueries({ queryKey: meQuery.queryKey });
  next = answer;
  refuse();
  expect(isEmpty()).toBe(true);
  await pass(WAIT);
}

it.each(["SETUP", "OPEN"])(
  "in the set-up, %s with an end: another tab has a new session, and it hears no lock",
  async (state) => {
    await refuseInSetUp(user(state));
    expect(asked).toEqual([WAIT, WAIT]);
    expect(client.getQueryData(meQuery.queryKey)?.appState).toBe(state);
    await pass(60_000);
    expect(tellTabs).not.toHaveBeenCalled();
    expect(lockedPage()).toEqual({ isLocked: false });
  },
);

it.each([
  ["SETUP without an end", user("SETUP", {})],
  ["LOCKED", LOCKED],
  ["an error", () => Promise.resolve(new Response("", { status: 500 }))],
])("in the set-up, %s: the other tabs hear the lock", async (_name, answer) => {
  await refuseInSetUp(answer);
  expect(tellTabs).toHaveBeenCalledExactlyOnceWith("locked");
});

/** GET /api/me of this person, before the page hears "locked". */
async function logIn(appState: string, loginMark: string): Promise<void> {
  next = user(appState, { ...ENDS, loginMark });
  await client.refetchQueries({ queryKey: meQuery.queryKey });
  client.setQueryData(keys.document("TEST"), "CANARY-1");
}

const OTHER_PERSON = { ...ENDS, loginMark: "TEST-mark-b" };

it("another person has unlocked: the other tabs hear the lock, and this page does not open again", async () => {
  await logIn("OPEN", "TEST-mark-a");
  next = user("OPEN", OTHER_PERSON);
  refuse();
  await pass(WAIT - 1);
  expect(tellTabs).not.toHaveBeenCalled();
  await pass(1);
  expect(tellTabs).toHaveBeenCalledExactlyOnceWith("locked");
  expect(asked).toEqual([WAIT]);
  await pass(60_000);
  expect(tellTabs).toHaveBeenCalledOnce();
  expect(lockedPage().isLocked).toBe(true);
  expect(isEmpty()).toBe(true);
});

it("another person, and GET /api/me has written it already: the page compares with the person before", async () => {
  await logIn("OPEN", "TEST-mark-a");
  const before = client.getQueryData(meQuery.queryKey);
  await logIn("LOCKED", "TEST-mark-b");
  next = user("OPEN", OTHER_PERSON);
  lockAsTold(client, before);
  await pass(100);
  // A call that gets "vault_locked" in the meantime. It knows only the person of now.
  lockAsTold(client);
  await pass(WAIT);
  expect(tellTabs).toHaveBeenCalledExactlyOnceWith("locked");
  expect(lockedPage().isLocked).toBe(true);
});

it.each(["SETUP", "OPEN"])(
  "in the set-up, %s of another person: a tab that shows papers already hears the lock",
  async (state) => {
    await logIn("SETUP", "TEST-mark-a");
    next = user(state, OTHER_PERSON);
    refuse();
    await pass(WAIT);
    expect(asked).toEqual([WAIT]);
    expect(tellTabs).toHaveBeenCalledExactlyOnceWith("locked");
  },
);

it.each(["OPEN", "SETUP"])(
  "%s of the same person: nobody hears a lock",
  async (state) => {
    await logIn(state, "TEST-mark-a");
    refuse();
    await pass(60_000);
    expect(tellTabs).not.toHaveBeenCalled();
    expect(lockedPage().isLocked).toBe(false);
  },
);

it("no answer: the other tabs hear the lock after the longest time, and a late OPEN changes nothing", async () => {
  const late = Promise.withResolvers<Response>();
  next = () => late.promise;
  refuse();
  await pass(LONGEST - 1);
  expect(tellTabs).not.toHaveBeenCalled();
  await pass(1);
  expect(tellTabs).toHaveBeenCalledExactlyOnceWith("locked");
  late.resolve(await user("OPEN")());
  await pass(60_000);
  expect(lockedPage().isLocked).toBe(true);
});

it("a second refusal does not make the longest time longer", async () => {
  next = SILENT;
  refuse();
  await pass(LONGEST - 100);
  lockAsTold(client);
  await pass(100);
  expect(tellTabs).toHaveBeenCalledExactlyOnceWith("locked");
  await pass(60_000);
  expect(tellTabs).toHaveBeenCalledOnce();
});

it("opens again only once in a minute: the next refusal is believed at once", async () => {
  refuse();
  await pass(WAIT);
  expect(lockedPage().isLocked).toBe(false);

  await pass(59_000);
  refuse();
  expect(tellTabs).toHaveBeenCalledExactlyOnceWith("locked");
  await pass(60_000);
  expect(asked).toEqual([]);
  expect(lockedPage().isLocked).toBe(true);

  endPageLock();
  refuse();
  await pass(WAIT);
  expect(lockedPage().isLocked).toBe(false);
  expect(tellTabs).toHaveBeenCalledOnce();
});

it("a page that the person has locked never opens again by itself", async () => {
  lockPage(client, "USER_LOCK");
  refuse();
  expect(tellTabs).toHaveBeenCalledTimes(2);
  await pass(60_000);
  expect(asked).toEqual([]);
  expect(lockedPage().isLocked).toBe(true);
});

it("a hidden tab tells the others at once", () => {
  vi.spyOn(document, "hidden", "get").mockReturnValue(true);
  refuse();
  expect(tellTabs).toHaveBeenCalledExactlyOnceWith("locked");
});

it.each([
  [
    "is hidden",
    () => {
      vi.spyOn(document, "hidden", "get").mockReturnValue(true);
      document.dispatchEvent(new Event("visibilitychange"));
    },
  ],
  ["goes away", () => window.dispatchEvent(new Event("pagehide"))],
  [
    "is kept for the button Back",
    () => {
      setLockedPage({ isLocked: false, isAway: true });
    },
  ],
])(
  "a tab that %s before the answer tells the others at once",
  async (_what, leave) => {
    refuse();
    await pass(100);
    leave();
    expect(tellTabs).toHaveBeenCalledExactlyOnceWith("locked");
    await pass(LONGEST);
    expect(asked).toEqual([]);
    expect(tellTabs).toHaveBeenCalledOnce();
  },
);

it("a tab that only becomes visible still waits", async () => {
  refuse();
  document.dispatchEvent(new Event("visibilitychange"));
  expect(tellTabs).not.toHaveBeenCalled();
  await pass(WAIT);
  expect(lockedPage().isLocked).toBe(false);
});

it("an unlock in the meantime ends the question", async () => {
  next = LOCKED;
  refuse();
  await pass(100);
  endPageLock();
  await pass(LONGEST);
  expect(tellTabs).not.toHaveBeenCalled();
  expect(lockedPage().isLocked).toBe(false);
});

it("a lock by the person in the meantime wins over the answer OPEN", async () => {
  refuse();
  await pass(100);
  lockPage(client, "USER_LOCK");
  expect(tellTabs).toHaveBeenCalledExactlyOnceWith("locked");
  await pass(LONGEST);
  expect(lockedPage().isLocked).toBe(true);
  expect(tellTabs).toHaveBeenCalledOnce();
});

it("asks again when another login has cleared the page in the meantime", async () => {
  const old = Promise.withResolvers<Response>();
  next = () => old.promise;
  refuse();
  await pass(WAIT);
  next = user("OPEN");
  clearPage(client, () => undefined);
  old.resolve(await LOCKED());
  await pass(0);
  expect(lockedPage().isLocked).toBe(false);
  expect(tellTabs).not.toHaveBeenCalled();
});
