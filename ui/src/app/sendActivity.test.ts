import type { QueryClient } from "@tanstack/react-query";
import { beforeEach, expect, it, vi } from "vitest";
import { makeQueryClient } from "../api/queryClient";
import { keys } from "../api/queryKeys";
import { connectSession } from "../api/sessionPort";
import { endPageLock, lockedPage } from "../session/lockedPage";
import { sendActivity } from "./sendActivity";
import { meQuery } from "./startQueries";

// What "Stay open" hears. watchActivity.test.ts shows when the page sends the call by itself.

const { signal } = new AbortController();
const USER = {
  appState: "OPEN" as const,
  roles: [],
  version: "TEST-0.0.1",
  idleEndsAt: "1970-01-01T00:15:00Z",
  totalEndsAt: "1970-01-01T01:00:00Z",
};

let client: QueryClient;

/** The activity call gets this code, and the question after it says how the vault is now. */
function refuseWith(code: string, now: object): void {
  vi.stubGlobal("fetch", (path: string) =>
    Promise.resolve(
      path === "/api/me"
        ? Response.json(now)
        : new Response(JSON.stringify({ code }), {
            status: 423,
            headers: { "Content-Type": "application/problem+json" },
          }),
    ),
  );
}

beforeEach(() => {
  endPageLock();
  connectSession({ openPeriod: () => ({ number: 1, signal }) });
  client = makeQueryClient();
  client.setQueryData(meQuery.queryKey, USER);
});

it("is no fault when the vault is locked: the page is empty at once, and it asks again", async () => {
  refuseWith("vault_locked", USER);
  await expect(sendActivity(client, signal)).resolves.toBeUndefined();
  expect(lockedPage().isLocked).toBe(true);
  expect(client.getQueryState(meQuery.queryKey)?.isInvalidated).toBe(true);
});

it("is no fault in the set-up when another tab has a new session: nothing is cleared", async () => {
  const setUp = { ...USER, appState: "SETUP" as const };
  client.setQueryData(meQuery.queryKey, setUp);
  client.setQueryData(keys.document("TEST"), "CANARY-1");
  refuseWith("vault_locked", setUp);
  await expect(sendActivity(client, signal)).resolves.toBeUndefined();
  expect(client.getQueryData(keys.document("TEST"))).toBe("CANARY-1");
});

it("rejects after each other refusal, so the page can say it", async () => {
  refuseWith("internal_error", USER);
  await expect(sendActivity(client, signal)).rejects.toMatchObject({
    code: "internal_error",
  });
});
