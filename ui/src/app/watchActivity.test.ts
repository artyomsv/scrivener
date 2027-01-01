import type { QueryClient } from "@tanstack/react-query";
import { afterEach, beforeEach, expect, it, onTestFinished, vi } from "vitest";
import { clearAtLock } from "../api/openedData";
import { makeQueryClient } from "../api/queryClient";
import { registerReactions } from "../api/reactions";
import { connectSession } from "../api/sessionPort";
import { endPageLock, setLockedPage } from "../session/lockedPage";
import { meQuery } from "./startQueries";
import { holdActivity, pauseActivity, watchActivity } from "./watchActivity";

const END = "1970-01-01T00:15:00Z";
const LATER = "1970-01-01T00:20:00Z";

let client: QueryClient;
let sent: Headers[];
let signals: AbortSignal[];
let hear: Map<string, (event: Event) => void>;
let stop: () => void;

function user(idleEndsAt: string, appState: "OPEN" | "SETUP" = "OPEN") {
  return {
    appState,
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
  signals = [];
  vi.stubGlobal("fetch", (_path: string, { headers, signal }: RequestInit) => {
    sent.push(new Headers(headers));
    if (signal) signals.push(signal);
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

it("nothing counts while the lock warning is open, also not the key that closes it", async () => {
  const end = pauseActivity();
  act("pointerdown");
  await vi.advanceTimersByTimeAsync(60_000);
  act("keydown");
  end();
  await vi.advanceTimersByTimeAsync(60_000);
  expect(sent).toEqual([]);
  act("keydown");
  await vi.advanceTimersByTimeAsync(0);
  expect(sent).toHaveLength(1);
});

it("the lock warning stops no call that runs, and an event from before it sends nothing", async () => {
  act("keydown");
  await vi.advanceTimersByTimeAsync(0);
  act("wheel");
  const end = pauseActivity();
  expect(signals.map(({ aborted }) => aborted)).toEqual([false]);
  await vi.advanceTimersByTimeAsync(30_000);
  end();
  await vi.advanceTimersByTimeAsync(30_000);
  expect(sent).toHaveLength(1);
});

it("a locked page sends nothing", async () => {
  setLockedPage({ isLocked: true });
  act("keydown");
  await vi.advanceTimersByTimeAsync(60_000);
  expect(sent).toEqual([]);
});

it("a hold stops the call that runs, and its late refusal locks nothing", async () => {
  let answer: (response: Response) => void = () => undefined;
  vi.stubGlobal("fetch", (_path: string, { signal }: RequestInit) => {
    if (signal) signals.push(signal);
    return new Promise<Response>((resolve) => {
      answer = resolve;
    });
  });
  const clear = vi.fn();
  const endReactions = registerReactions({ clear });
  act("pointerdown");
  await vi.advanceTimersByTimeAsync(0);
  expect(signals.map(({ aborted }) => aborted)).toEqual([false]);

  const end = holdActivity();
  expect(signals.map(({ aborted }) => aborted)).toEqual([true]);
  answer(Response.json({ code: "vault_locked" }, { status: 423 }));
  await vi.advanceTimersByTimeAsync(0);
  expect(clear).not.toHaveBeenCalled();
  end();
  endReactions();
});

it("sends nothing during a hold, also for an event from before it", async () => {
  act("keydown");
  await vi.advanceTimersByTimeAsync(0);
  act("wheel");
  const end = holdActivity();
  const endOther = holdActivity();
  await vi.advanceTimersByTimeAsync(30_000);
  end();
  // A second call must not end the hold of somebody else.
  end();
  act("keydown");
  await vi.advanceTimersByTimeAsync(0);
  expect(sent).toHaveLength(1);

  endOther();
  act("keydown");
  await vi.advanceTimersByTimeAsync(0);
  expect(sent).toHaveLength(2);
});

it("sends nothing while the page asks for the user again, but it does after a failed question", async () => {
  // The call that ended the session is over, and the next answer has no end any more.
  await client.invalidateQueries({ queryKey: meQuery.queryKey });
  const question = Promise.withResolvers<never>();
  const asked = client.query({
    queryKey: meQuery.queryKey,
    queryFn: () => question.promise,
    retry: false,
  });
  act("pointerdown");
  await vi.advanceTimersByTimeAsync(0);
  expect(sent).toEqual([]);

  question.reject(new Error("TEST"));
  await expect(asked).rejects.toThrow("TEST");
  act("pointerdown");
  await vi.advanceTimersByTimeAsync(0);
  expect(sent).toHaveLength(1);
});

it("a hold also stops the question after a refusal in the set-up", async () => {
  client.setQueryData(meQuery.queryKey, user(END, "SETUP"));
  const paths: string[] = [];
  vi.stubGlobal("fetch", (path: string) => {
    paths.push(path);
    return path === "/api/me"
      ? new Promise<Response>(() => undefined)
      : Promise.resolve(
          new Response(JSON.stringify({ code: "vault_locked" }), {
            status: 423,
            headers: { "Content-Type": "application/problem+json" },
          }),
        );
  });
  const clear = vi.fn();
  onTestFinished(clearAtLock(clear));
  act("pointerdown");
  await vi.advanceTimersByTimeAsync(500);
  expect(paths).toEqual(["/api/vault/activity", "/api/me"]);

  const end = holdActivity();
  await vi.advanceTimersByTimeAsync(2_000);
  expect(clear).not.toHaveBeenCalled();
  end();
});
