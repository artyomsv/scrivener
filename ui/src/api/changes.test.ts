import { type QueryClient, QueryObserver } from "@tanstack/react-query";
import { afterEach, beforeEach, expect, it, vi } from "vitest";
import { connection, holdPolling, pollNow, startPolling } from "./changes";
import type { Changes } from "./generated";
import { makeQueryClient } from "./queryClient";
import { keys, READS } from "./queryKeys";
import { connectSession } from "./sessionPort";

const ID = "00000000-0000-4000-8000-000000000001";
const OTHER = "00000000-0000-4000-8000-000000000002";
const CURSOR = "00000000-0000-4000-8000-000000000000";
const NOW = "Thu, 01 Jan 1970 00:00:10 GMT";

let client: QueryClient;
let answer: Changes | undefined;
let asked: {
  address: string;
  headers: Headers;
  signal: AbortSignal | null | undefined;
}[];
let isHidden: boolean;
/** The server takes the call and never answers. */
let isSilent: boolean;
/** The server is there, but it answers with this error. */
let refused: { status: number; headers: Record<string, string> } | undefined;
let stop: (() => void) | undefined;
/** The end of each hold. A test that fails must not leave one for the next test. */
let ends: (() => void)[];

function changes(
  number: number,
  items: Changes["items"] = [],
  reset = false,
): Changes {
  return {
    cursor: `${CURSOR}-${String(number)}`,
    reset,
    appState: "OPEN",
    items,
  };
}

function show(hidden: boolean): void {
  isHidden = hidden;
  document.dispatchEvent(new Event("visibilitychange"));
}

function isOld(key: readonly unknown[]): boolean | undefined {
  return client.getQueryState(key)?.isInvalidated;
}

function hold(): () => void {
  const end = holdPolling();
  ends.push(end);
  return end;
}

async function pass(milliseconds: number): Promise<void> {
  await vi.advanceTimersByTimeAsync(milliseconds);
}

beforeEach(() => {
  vi.useFakeTimers();
  // The longest pause, so that each time in a test is exact.
  vi.spyOn(Math, "random").mockReturnValue(1);
  client = makeQueryClient();
  answer = changes(1);
  asked = [];
  ends = [];
  isHidden = false;
  isSilent = false;
  refused = undefined;
  vi.spyOn(document, "hidden", "get").mockImplementation(() => isHidden);
  const { signal } = new AbortController();
  connectSession({ openPeriod: () => ({ number: 1, signal }) });
  vi.stubGlobal(
    "fetch",
    (address: string, { headers, signal }: RequestInit) => {
      asked.push({ address, headers: new Headers(headers), signal });
      if (isSilent) {
        // As a browser: only the end of the call is an error.
        return new Promise((_, fail) => {
          signal?.addEventListener("abort", () => {
            fail(new DOMException("TEST", "AbortError"));
          });
        });
      }
      if (refused !== undefined) {
        return Promise.resolve(new Response(null, refused));
      }
      return answer === undefined
        ? Promise.reject(new TypeError("TEST"))
        : Promise.resolve(Response.json(answer, { headers: { Date: NOW } }));
    },
  );
});

afterEach(() => {
  stop?.();
  for (const end of ends) end();
  vi.useRealTimers();
  vi.restoreAllMocks();
});

it("asks each 15 seconds with the last cursor, and never as an action of the user", async () => {
  stop = startPolling(client, vi.fn());
  await pass(0);
  answer = changes(2);
  await pass(14_999);
  expect(asked).toHaveLength(1);
  await pass(1);
  await pass(15_000);
  expect(asked.map(({ address }) => address)).toEqual([
    "/api/changes",
    `/api/changes?after=${CURSOR}-1`,
    `/api/changes?after=${CURSOR}-2`,
  ]);
  for (const { headers } of asked) {
    expect(headers.has("X-Docvault-Activity")).toBe(false);
  }
});

it("asks each 3 seconds while a page shows an active job", async () => {
  const jobs = new QueryObserver(client, {
    queryKey: keys.jobs(),
    queryFn: () => ({ items: [{ state: "RUNNING" }] }),
  });
  const leave = jobs.subscribe(() => undefined);
  await pass(0);
  stop = startPolling(client, vi.fn());
  await pass(3_000);
  expect(asked).toHaveLength(2);
  client.setQueryData(keys.jobs(), { items: [{ state: "DONE" }] });
  await pass(3_000);
  await pass(14_999);
  expect(asked).toHaveLength(3);
  leave();
});

it("a hidden tab does not ask, and asks at once when it is visible", async () => {
  stop = startPolling(client, vi.fn());
  await pass(0);
  show(true);
  await pass(120_000);
  expect(asked).toHaveLength(1);
  show(false);
  await pass(0);
  expect(asked).toHaveLength(2);
});

it("does not ask while somebody holds it, and asks at once after that", async () => {
  stop = startPolling(client, vi.fn());
  await pass(0);
  const goOn = hold();
  await pass(60_000);
  pollNow();
  await pass(0);
  expect(asked).toHaveLength(1);
  goOn();
  goOn();
  await pass(0);
  expect(asked).toHaveLength(2);
  await pass(15_000);
  expect(asked).toHaveLength(3);
});

it("a loop that starts while somebody holds the polling asks only after the end of the hold", async () => {
  const goOn = hold();
  stop = startPolling(client, vi.fn());
  await pass(60_000);
  expect(asked).toHaveLength(0);
  goOn();
  await pass(0);
  expect(asked).toHaveLength(1);
});

it("stops the poll that runs when somebody holds it, and counts no failure", async () => {
  isSilent = true;
  const onAnswer = vi.fn();
  stop = startPolling(client, onAnswer);
  await pass(0);
  // Three failures would be a lost connection.
  for (const number of [1, 2, 3]) {
    const goOn = hold();
    expect(asked[number - 1]?.signal?.aborted).toBe(true);
    await pass(60_000);
    expect(asked).toHaveLength(number);
    goOn();
    await pass(0);
  }
  expect(asked).toHaveLength(4);
  expect(connection().isLost).toBe(false);
  expect(onAnswer).not.toHaveBeenCalled();
});

it("the pause doubles up to 60 seconds, and the third failure says it", async () => {
  stop = startPolling(client, vi.fn());
  await pass(0);
  expect(connection()).toEqual({
    isLost: false,
    hasError: false,
    lastGood: 10_000,
  });
  answer = undefined;
  await pass(15_000);
  await pass(30_000);
  expect(connection().isLost).toBe(false);
  await pass(60_000);
  expect(connection()).toEqual({
    isLost: true,
    hasError: false,
    lastGood: 10_000,
  });
  expect(asked).toHaveLength(4);
  await pass(59_999);
  expect(asked).toHaveLength(4);
  answer = changes(2);
  pollNow();
  await pass(0);
  expect(connection().isLost).toBe(false);
});

it("a poll without an answer ends after 10 seconds, and the loop goes on", async () => {
  isSilent = true;
  stop = startPolling(client, vi.fn());
  // 10 seconds without an answer, and the pause after the first and the second failure.
  await pass(10_000 + 30_000);
  expect(asked).toHaveLength(2);
  await pass(10_000 + 60_000);
  expect(asked).toHaveLength(3);
  expect(connection().isLost).toBe(false);
  await pass(10_000);
  expect(connection()).toMatchObject({ isLost: true, hasError: false });
  isSilent = false;
  await pass(60_000);
  expect(asked).toHaveLength(4);
  expect(connection().isLost).toBe(false);
});

it("waits as long as the server says, and an error is no lost connection", async () => {
  refused = { status: 429, headers: { "Retry-After": "100" } };
  stop = startPolling(client, vi.fn());
  await pass(99_999);
  expect(asked).toHaveLength(1);
  await pass(1);
  expect(asked).toHaveLength(2);
  await pass(100_000);
  expect(asked).toHaveLength(3);
  expect(connection()).toMatchObject({ isLost: true, hasError: true });
});

it("an item marks the data of its kind and its ID", async () => {
  const list = keys.documentList({ offset: 0 });
  const vault = READS["/api/vault"];
  const me = READS["/api/me"];
  for (const key of [
    keys.document(ID),
    keys.document(OTHER),
    list,
    vault,
    me,
  ]) {
    client.setQueryData(key, { TEST: 1 });
  }
  // A value set belongs to a document, so its key has another ID.
  client.setQueryData(keys.values(OTHER), { TEST: 1 });
  answer = changes(1, [
    { kind: "document", id: ID, version: 1 },
    { kind: "value_set", id: ID, version: 1 },
    { kind: "unlock_method", id: ID },
  ]);
  stop = startPolling(client, vi.fn());
  await pass(0);
  expect(isOld(keys.document(ID))).toBe(true);
  expect(isOld(list)).toBe(true);
  expect(isOld(keys.values(OTHER))).toBe(true);
  expect(isOld(vault)).toBe(true);
  expect(isOld(keys.document(OTHER))).toBe(false);
  expect(isOld(me)).toBe(false);
});

it("the same version a second time is news too", async () => {
  answer = changes(1, [{ kind: "vault", id: ID, version: 1 }]);
  stop = startPolling(client, vi.fn());
  await pass(0);
  client.setQueryData(READS["/api/vault"], { version: 1 });
  await pass(15_000);
  expect(isOld(READS["/api/vault"])).toBe(true);
});

it("reset marks all data as old", async () => {
  const all = [
    keys.document(ID),
    READS["/api/me"],
    READS["/api/public-config"],
  ];
  for (const key of all) client.setQueryData(key, { TEST: 1 });
  answer = changes(1, [], true);
  stop = startPolling(client, vi.fn());
  await pass(0);
  expect(all.map(isOld)).toEqual([true, true, true]);
});

it("a read that runs may finish, and then one more follows", async () => {
  const reads: PromiseWithResolvers<string>[] = [];
  const signals: AbortSignal[] = [];
  const page = new QueryObserver(client, {
    queryKey: keys.document(ID),
    queryFn: ({ signal }) => {
      const next = Promise.withResolvers<string>();
      reads.push(next);
      signals.push(signal);
      return next.promise;
    },
  });
  const leave = page.subscribe(() => undefined);
  answer = changes(1, [{ kind: "document", id: ID, version: 1 }]);
  stop = startPolling(client, vi.fn());
  await pass(0);
  answer = changes(2, [{ kind: "document", id: ID, version: 2 }]);
  await pass(15_000);
  expect(reads).toHaveLength(1);
  expect(signals[0]?.aborted).toBe(false);
  reads[0]?.resolve("TEST-1");
  await pass(0);
  expect(reads).toHaveLength(2);
  reads[1]?.resolve("TEST-2");
  await pass(0);
  expect(reads).toHaveLength(2);
  leave();
});
