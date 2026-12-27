import { type QueryClient, QueryObserver } from "@tanstack/react-query";
import { afterEach, beforeEach, expect, it, vi } from "vitest";
import { ApiFault } from "../api/apiError";
import { apiFetch } from "../api/apiFetch";
import { makeQueryClient } from "../api/queryClient";
import { keys } from "../api/queryKeys";
import { connectSession } from "../api/sessionPort";
import { endPageLock, lockedPage } from "../session/lockedPage";
import { freeOpenedReads, openPeriod } from "../session/openPeriod";
import { tellTabs } from "../session/tabMessages";
import { askIfLocked } from "./askIfLocked";
import { registerStartReactions } from "./startReactions";
import { meQuery } from "./startQueries";

vi.mock("../session/tabMessages", { spy: true });

const REFUSED = new ApiFault({ status: 423, code: "vault_locked" }, "POST");
const ENDS = {
  idleEndsAt: "1970-01-01T00:15:00Z",
  totalEndsAt: "1970-01-01T01:00:00Z",
};

let client: QueryClient;
let asked: string[];
/** What GET /api/me answers. */
let next: () => Promise<Response>;
let ends: (() => void)[];

function user(appState: string, times: object = ENDS): () => Promise<Response> {
  return () =>
    Promise.resolve(
      Response.json({ appState, roles: [], version: "TEST", ...times }),
    );
}

function count(address: string): number {
  return asked.filter((each) => each === address).length;
}

/** The page knows the user, and it holds data of the open vault. */
async function open(appState: string): Promise<void> {
  next = user(appState);
  const page = new QueryObserver(client, meQuery);
  ends = [
    page.subscribe(() => undefined),
    registerStartReactions(client, () => undefined),
  ];
  await vi.advanceTimersByTimeAsync(0);
  client.setQueryData(keys.document("TEST"), "CANARY-1");
  asked = [];
}

function isEmpty(): boolean {
  return client.getQueryData(keys.document("TEST")) === undefined;
}

async function ask(milliseconds: number): Promise<void> {
  void askIfLocked(client, REFUSED);
  await vi.advanceTimersByTimeAsync(milliseconds);
}

beforeEach(() => {
  vi.useFakeTimers();
  connectSession({ openPeriod });
  endPageLock();
  vi.mocked(tellTabs).mockClear();
  client = makeQueryClient();
  vi.stubGlobal("fetch", (address: string) => {
    asked.push(address);
    return address === "/api/me" ? next() : user("OPEN")();
  });
  asked = [];
});

afterEach(() => {
  for (const end of ends) end();
  vi.useRealTimers();
  endPageLock();
  freeOpenedReads();
});

it.each(["OPEN", "SETUP"])(
  "%s with a session: nothing is cleared, no call stops, and the page asks once",
  async (state) => {
    await open(state);
    const { signal } = openPeriod();
    const idleEndsAt = "1970-01-01T00:20:00Z";
    next = user(state, { ...ENDS, idleEndsAt });
    await ask(60_000);
    expect(lockedPage().isLocked).toBe(false);
    expect(isEmpty()).toBe(false);
    expect(signal.aborted).toBe(false);
    expect(tellTabs).not.toHaveBeenCalled();
    expect(count("/api/me")).toBe(1);
    expect(client.getQueryData(meQuery.queryKey)?.idleEndsAt).toBe(idleEndsAt);
  },
);

it("a locked vault empties the page at once, and the other tabs hear it", async () => {
  await open("OPEN");
  next = user("LOCKED", {});
  await ask(0);
  expect(lockedPage().isLocked).toBe(true);
  expect(isEmpty()).toBe(true);
  expect(tellTabs).toHaveBeenCalledExactlyOnceWith("locked");
});

it("an error empties the page at once", async () => {
  await open("OPEN");
  next = () => Promise.reject(new TypeError("TEST"));
  await ask(0);
  expect(lockedPage().isLocked).toBe(true);
  expect(isEmpty()).toBe(true);
});

it("without an answer, the page is empty after 1 second", async () => {
  await open("OPEN");
  next = () => new Promise(() => undefined);
  await ask(999);
  expect(isEmpty()).toBe(false);
  await vi.advanceTimersByTimeAsync(1);
  expect(lockedPage().isLocked).toBe(true);
  expect(isEmpty()).toBe(true);
});

it("an older question that is still open does not count", async () => {
  await open("OPEN");
  const older = Promise.withResolvers<Response>();
  next = () => older.promise;
  void client.invalidateQueries({ queryKey: meQuery.queryKey });
  await vi.advanceTimersByTimeAsync(0);
  next = user("LOCKED", {});
  void askIfLocked(client, REFUSED);
  older.resolve(await user("OPEN")());
  await vi.advanceTimersByTimeAsync(0);
  expect(lockedPage().isLocked).toBe(true);
  expect(isEmpty()).toBe(true);
});

it("starts no read of opened data before the answer is there", async () => {
  await open("OPEN");
  const answer = Promise.withResolvers<Response>();
  next = () => answer.promise;
  await ask(0);
  void apiFetch("/api/vault", { userAction: false });
  await vi.advanceTimersByTimeAsync(0);
  expect(count("/api/vault")).toBe(0);
  answer.resolve(await user("OPEN")());
  await vi.advanceTimersByTimeAsync(0);
  expect(count("/api/vault")).toBe(1);
});

it.each([
  ["no session", user("SETUP", {})],
  ["no answer", () => new Promise<Response>(() => undefined)],
])(
  "the set-up with %s: this tab forgets the vault, and no other tab hears it",
  async (_name, answer) => {
    await open("SETUP");
    next = answer;
    await ask(1_000);
    expect(isEmpty()).toBe(true);
    expect(lockedPage().isLocked).toBe(false);
    expect(tellTabs).not.toHaveBeenCalled();
  },
);
