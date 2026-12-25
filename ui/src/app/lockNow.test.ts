import { beforeEach, expect, it, vi } from "vitest";
import { makeQueryClient } from "../api/queryClient";
import { keys } from "../api/queryKeys";
import { connectSession } from "../api/sessionPort";
import { openPeriod } from "../session/openPeriod";
import { lockNow } from "./lockNow";

beforeEach(() => {
  connectSession({ openPeriod });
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
});
