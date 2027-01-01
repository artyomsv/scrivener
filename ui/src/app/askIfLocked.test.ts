import { type QueryClient, QueryObserver } from "@tanstack/react-query";
import { afterEach, beforeEach, expect, it, vi } from "vitest";
import { apiFetch } from "../api/apiFetch";
import { makeQueryClient } from "../api/queryClient";
import { keys } from "../api/queryKeys";
import { connectSession } from "../api/sessionPort";
import { endPageLock, lockedPage } from "../session/lockedPage";
import { freeOpenedReads, openPeriod } from "../session/openPeriod";
import { tellTabs } from "../session/tabMessages";
import { askIfLocked } from "./askIfLocked";
import { meQuery } from "./startQueries";

// Only for the set-up. lockAsTold.test.ts has the open vault.

vi.mock("../session/tabMessages", { spy: true });

/** As in vaultQuestion.ts and in part 08, section 4. */
const WAIT = 300;
const LONGEST = 800;

const ENDS = {
  idleEndsAt: "1970-01-01T00:15:00Z",
  totalEndsAt: "1970-01-01T01:00:00Z",
};

let client: QueryClient;
let asked: string[];
/** What GET /api/me answers. */
let next: () => Promise<Response>;
let end: () => void;
let stop: AbortController;

function user(appState: string, times: object = ENDS): () => Promise<Response> {
  return () =>
    Promise.resolve(
      Response.json({ appState, roles: [], version: "TEST", ...times }),
    );
}

const SILENT = () => new Promise<Response>(() => undefined);

function count(address: string): number {
  return asked.filter((each) => each === address).length;
}

function isEmpty(): boolean {
  return client.getQueryData(keys.document("TEST")) === undefined;
}

async function pass(milliseconds: number): Promise<void> {
  await vi.advanceTimersByTimeAsync(milliseconds);
}

async function ask(milliseconds: number): Promise<void> {
  void askIfLocked(client, stop.signal);
  await pass(milliseconds);
}

beforeEach(async () => {
  vi.useFakeTimers();
  connectSession({ openPeriod });
  endPageLock();
  client = makeQueryClient();
  next = user("SETUP");
  vi.stubGlobal("fetch", (address: string) => {
    asked.push(address);
    return address === "/api/me" ? next() : user("SETUP")();
  });
  asked = [];
  stop = new AbortController();
  end = new QueryObserver(client, meQuery).subscribe(() => undefined);
  await pass(0);
  client.setQueryData(keys.document("TEST"), "CANARY-1");
  asked = [];
  vi.mocked(tellTabs).mockClear();
});

afterEach(() => {
  end();
  vi.useRealTimers();
  endPageLock();
  freeOpenedReads();
});

it("with a session: nothing is cleared, no call stops, and the page asks once", async () => {
  const { signal } = openPeriod();
  const idleEndsAt = "1970-01-01T00:20:00Z";
  next = user("SETUP", { ...ENDS, idleEndsAt });
  await ask(WAIT - 1);
  // The browser can still have the old cookie.
  expect(count("/api/me")).toBe(0);
  await pass(60_000);
  expect(isEmpty()).toBe(false);
  expect(signal.aborted).toBe(false);
  expect(tellTabs).not.toHaveBeenCalled();
  expect(count("/api/me")).toBe(1);
  expect(client.getQueryData(meQuery.queryKey)?.idleEndsAt).toBe(idleEndsAt);
});

it.each([
  ["no session", user("SETUP", {}), WAIT],
  ["an error", () => Promise.reject(new TypeError("TEST")), WAIT],
  ["no answer", SILENT, LONGEST],
])(
  "%s: this tab forgets the vault, and no other tab hears it",
  async (_name, answer, time) => {
    next = answer;
    await ask(time - 1);
    expect(isEmpty()).toBe(false);
    await pass(1);
    expect(isEmpty()).toBe(true);
    expect(lockedPage().isLocked).toBe(false);
    expect(tellTabs).not.toHaveBeenCalled();
  },
);

it.each([
  ["SETUP", ENDS],
  ["OPEN", ENDS],
  ["LOCKED", {}],
])(
  "%s of another person: this tab forgets the vault, and the other tabs hear it at once",
  async (state, times) => {
    next = user("SETUP", { ...ENDS, loginMark: "TEST-mark-a" });
    await client.refetchQueries({ queryKey: meQuery.queryKey });
    client.setQueryData(keys.document("TEST"), "CANARY-1");
    next = user(state, { ...times, loginMark: "TEST-mark-b" });
    await ask(WAIT - 1);
    expect(isEmpty()).toBe(false);
    expect(tellTabs).not.toHaveBeenCalled();
    await pass(1);
    expect(isEmpty()).toBe(true);
    expect(tellTabs).toHaveBeenCalledExactlyOnceWith("locked");
  },
);

it("the same person: no tab hears it, and nothing is cleared", async () => {
  next = user("SETUP", { ...ENDS, loginMark: "TEST-mark-a" });
  await client.refetchQueries({ queryKey: meQuery.queryKey });
  client.setQueryData(keys.document("TEST"), "CANARY-1");
  await ask(LONGEST);
  expect(isEmpty()).toBe(false);
  expect(tellTabs).not.toHaveBeenCalled();
});

it("starts no read of opened data before the answer is there", async () => {
  const answer = Promise.withResolvers<Response>();
  next = () => answer.promise;
  await ask(0);
  void apiFetch("/api/vault", { userAction: false });
  await pass(WAIT);
  expect(count("/api/vault")).toBe(0);
  answer.resolve(await user("SETUP")());
  await pass(0);
  expect(count("/api/vault")).toBe(1);
});

it.each([
  ["an error", () => Promise.reject(new TypeError("TEST"))],
  ["no session", user("SETUP", {})],
])(
  "the question ends when the session changes, and %s stops no call",
  async (_name, late) => {
    const answer = Promise.withResolvers<undefined>();
    next = () => answer.promise.then(late);
    await ask(WAIT + 100);
    stop.abort();
    const { signal } = openPeriod();
    answer.resolve(undefined);
    await pass(2_000);
    expect(signal.aborted).toBe(false);
    expect(isEmpty()).toBe(false);
  },
);
