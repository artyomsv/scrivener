import type { QueryClient } from "@tanstack/react-query";
import { afterEach, beforeEach, expect, it, vi } from "vitest";
import { makeQueryClient } from "../api/queryClient";
import { connectSession } from "../api/sessionPort";
import { endPageLock, setLockedPage } from "../session/lockedPage";
import { meQuery } from "./startQueries";
import { holdActivity, watchActivity } from "./watchActivity";

const END = "1970-01-01T00:15:00Z";
const LATER = "1970-01-01T00:20:00Z";

let client: QueryClient;
let sent: Headers[];
let hear: Map<string, (event: Event) => void>;
let stop: () => void;

function user(idleEndsAt: string) {
  return {
    appState: "OPEN" as const,
    roles: [],
    version: "TEST",
    idleEndsAt,
    totalEndsAt: "1970-01-01T01:00:00Z",
  };
}

/** A script cannot make an event that is trusted, so the test calls the listener itself. */
function act(name: string, isTrusted = true, repeat = false): void {
  hear.get(name)?.({ isTrusted, repeat } as unknown as Event);
}

beforeEach(() => {
  vi.useFakeTimers();
  endPageLock();
  client = makeQueryClient();
  client.setQueryData(meQuery.queryKey, user(END));
  const { signal } = new AbortController();
  connectSession({ openPeriod: () => ({ number: 1, signal }) });
  sent = [];
  vi.stubGlobal("fetch", (_path: string, { headers }: RequestInit) => {
    sent.push(new Headers(headers));
    return Promise.resolve(Response.json(user(LATER)));
  });
  hear = new Map();
  vi.spyOn(window, "addEventListener").mockImplementation(
    (name: string, listener: EventListenerOrEventListenerObject) => {
      if (typeof listener === "function") hear.set(name, listener);
    },
  );
  stop = watchActivity(client);
});

afterEach(() => {
  stop();
  vi.useRealTimers();
  vi.restoreAllMocks();
});

it("hears a key, a pointer, a wheel and a touch, and no movement", () => {
  expect([...hear.keys()]).toEqual([
    "keydown",
    "pointerdown",
    "wheel",
    "touchstart",
  ]);
});

it("sends the first event at once and the next ones after 30 seconds", async () => {
  act("keydown");
  await vi.advanceTimersByTimeAsync(0);
  expect(sent).toHaveLength(1);
  expect(sent[0]?.get("X-Docvault-Activity")).toBe("user");
  expect(client.getQueryData(meQuery.queryKey)?.idleEndsAt).toBe(LATER);
  act("wheel");
  act("pointerdown");
  await vi.advanceTimersByTimeAsync(29_999);
  expect(sent).toHaveLength(1);
  await vi.advanceTimersByTimeAsync(1);
  expect(sent).toHaveLength(2);
  await vi.advanceTimersByTimeAsync(120_000);
  expect(sent).toHaveLength(2);
});

it("an event of a script does not count", async () => {
  act("keydown", false);
  await vi.advanceTimersByTimeAsync(60_000);
  expect(sent).toEqual([]);
});

it("a key that is held down counts once", async () => {
  act("keydown");
  await vi.advanceTimersByTimeAsync(0);
  act("keydown", true, true);
  await vi.advanceTimersByTimeAsync(60_000);
  expect(sent).toHaveLength(1);
});

it("nothing counts while the lock warning is open", async () => {
  const end = holdActivity();
  act("keydown");
  act("pointerdown");
  await vi.advanceTimersByTimeAsync(60_000);
  expect(sent).toEqual([]);
  end();
  act("keydown");
  await vi.advanceTimersByTimeAsync(0);
  expect(sent).toHaveLength(1);
});

it("a locked page sends nothing", async () => {
  setLockedPage({ isLocked: true });
  act("keydown");
  await vi.advanceTimersByTimeAsync(60_000);
  expect(sent).toEqual([]);
});
