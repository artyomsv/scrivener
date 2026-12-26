// @vitest-environment node
import {
  MutationObserver,
  type QueryClient,
  QueryObserver,
} from "@tanstack/react-query";
import { afterEach, beforeEach, expect, it, vi } from "vitest";
import type { Method } from "./apiError";
import { apiFetch } from "./apiFetch";
import { forgetOpened, makeQueryClient } from "./queryClient";
import { keys } from "./queryKeys";
import { connectSession } from "./sessionPort";

const server = vi.fn<typeof fetch>();
let client: QueryClient;

beforeEach(() => {
  vi.useFakeTimers();
  const { signal } = new AbortController();
  connectSession({ openPeriod: () => ({ number: 1, signal }) });
  server.mockReset();
  vi.stubGlobal("fetch", server);
  client = makeQueryClient();
});

afterEach(() => {
  client.clear();
  vi.useRealTimers();
});

function answersWith(status: number, headers = {}): void {
  server.mockImplementation(() =>
    Promise.resolve(new Response(null, { status, headers })),
  );
}

/** Starts a query and gives the number of calls after each of these pauses. */
async function callsAfter(
  pauses: number[],
  method: Method = "GET",
): Promise<number[]> {
  const query = client.query({
    queryKey: keys.jobs(),
    queryFn: ({ signal }) =>
      apiFetch("/api/jobs", { method, userAction: false, signal }),
  });
  query.catch(() => undefined);
  const counts: number[] = [];
  for (const pause of pauses) {
    await vi.advanceTimersByTimeAsync(pause);
    counts.push(server.mock.calls.length);
  }
  return counts;
}

it("repeats a GET without a connection after 1 and 2 seconds, and then no more", async () => {
  server.mockRejectedValue(new TypeError("TEST"));
  expect(await callsAfter([0, 999, 1, 1999, 1, 60_000])).toEqual([
    1, 1, 2, 2, 3, 3,
  ]);
});

it("waits as long as Retry-After says", async () => {
  answersWith(503, { "Retry-After": "7" });
  expect(await callsAfter([0, 6999, 1, 6999, 1, 60_000])).toEqual([
    1, 1, 2, 2, 3, 3,
  ]);
});

it.each([400, 401, 404, 409, 423, 429, 500])(
  "never repeats a GET with status %d",
  async (status) => {
    answersWith(status);
    expect(await callsAfter([60_000])).toEqual([1]);
  },
);

it("never repeats another method", async () => {
  answersWith(503);
  expect(await callsAfter([60_000], "POST")).toEqual([1]);
});

it("never repeats a change", async () => {
  answersWith(503);
  const change = new MutationObserver(client, {
    mutationFn: () =>
      apiFetch("/api/account", { method: "PATCH", userAction: true }),
  });
  change.mutate().catch(() => undefined);
  await vi.advanceTimersByTimeAsync(60_000);
  expect(server).toHaveBeenCalledOnce();
});

it("has the times of part 08, section 3.2", () => {
  expect(client.getDefaultOptions().queries).toMatchObject({
    staleTime: 30_000,
    gcTime: 300_000,
    refetchOnWindowFocus: false,
  });
});

it("a lock drops the opened data and the changes, and keeps the rest", () => {
  client.setQueryData(keys.document("TEST"), "CANARY-1");
  client.setQueryData(keys.jobs(), "TEST");
  client.getMutationCache().build(client, { mutationKey: ["CANARY-2"] });
  forgetOpened(client);
  expect(client.getQueryData(keys.document("TEST"))).toBeUndefined();
  expect(client.getQueryData(keys.jobs())).toBe("TEST");
  expect(client.getMutationCache().getAll()).toEqual([]);
});

it("a lock takes the data away from a page that stays", async () => {
  const queryKey = ["open", "TEST"];
  client.setQueryData(queryKey, "CANARY-1");
  const page = new QueryObserver(client, { queryKey, enabled: false });
  const seen: unknown[] = [];
  const end = page.subscribe(({ data }) => {
    seen.push(data);
  });
  expect(page.getCurrentResult().data).toBe("CANARY-1");
  forgetOpened(client);
  await vi.advanceTimersByTimeAsync(1);
  expect(seen).toEqual([undefined]);
  end();
});
