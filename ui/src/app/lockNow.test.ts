import { afterEach, beforeEach, expect, it, vi } from "vitest";
import { makeQueryClient } from "../api/queryClient";
import { keys, READS } from "../api/queryKeys";
import { connectSession } from "../api/sessionPort";
import { endPageLock, lockedPage } from "../session/lockedPage";
import { openPeriod } from "../session/openPeriod";
import { lockNow } from "./lockNow";

beforeEach(() => {
  connectSession({ openPeriod });
  endPageLock();
});

afterEach(() => {
  vi.useRealTimers();
});

it("empties the page first, and then the server locks", async () => {
  const client = makeQueryClient();
  client.setQueryData(keys.document("TEST"), "CANARY-1");
  const { signal } = openPeriod();
  const seen: unknown[] = [];
  vi.stubGlobal("fetch", (address: string, request: RequestInit) => {
    seen.push(
      `${request.method ?? ""} ${address}`,
      request.body,
      client.getQueryData(keys.document("TEST")),
      signal.aborted,
    );
    return Promise.resolve(new Response(null, { status: 204 }));
  });
  await lockNow(client);
  expect(seen).toEqual([
    "POST /api/vault/lock",
    '{"scope":"THIS"}',
    undefined,
    true,
  ]);
});

it("says when the server did not lock", async () => {
  vi.stubGlobal("fetch", () => Promise.reject(new TypeError("TEST")));
  await expect(lockNow(makeQueryClient())).rejects.toMatchObject({
    code: "network",
  });
  expect(lockedPage()).toEqual({
    isLocked: true,
    failed: { scope: "THIS", openUntil: undefined },
  });
});

it.each([
  ["1970-01-01T00:40:00.000Z", "1970-01-01T00:15:00.000Z"],
  ["1970-01-01T00:10:00.000Z", "1970-01-01T00:10:00.000Z"],
])("total end %s: the vault can stay open until %s", async (end, until) => {
  vi.useFakeTimers({ now: 0 });
  vi.stubGlobal("fetch", () => Promise.reject(new TypeError("TEST")));
  const client = makeQueryClient();
  // The idle end that the page knows is old: another tab or a call has moved it.
  client.setQueryData(READS["/api/me"], {
    appState: "OPEN",
    idleEndsAt: "1970-01-01T00:01:00.000Z",
    totalEndsAt: end,
  });
  await expect(lockNow(client, "ALL")).rejects.toThrow();
  expect(lockedPage().failed).toEqual({ scope: "ALL", openUntil: until });
});

it("without a login there is nothing that stays open", async () => {
  vi.stubGlobal("fetch", () =>
    Promise.resolve(
      new Response('{"code":"login_required"}', {
        status: 401,
        headers: { "Content-Type": "application/problem+json" },
      }),
    ),
  );
  await expect(lockNow(makeQueryClient())).rejects.toThrow();
  expect(lockedPage().failed).toBeUndefined();
});
