import type { QueryClient } from "@tanstack/react-query";
import { afterEach, beforeEach, expect, it, vi } from "vitest";
import { apiFetch } from "../api/apiFetch";
import { makeQueryClient } from "../api/queryClient";
import { keys, READS } from "../api/queryKeys";
import { connectSession } from "../api/sessionPort";
import { endPageLock, lockedPage } from "../session/lockedPage";
import { openPeriod } from "../session/openPeriod";
import { pendingFiles, sendFiles } from "../session/pendingFiles";
import { contentCalls, fakeUploads } from "../test/fakeUploads";
import { dropLockReason, readLockReason } from "../session/returnPath";
import { registerStartReactions } from "./startReactions";

const openPage = vi.fn<(page: string) => void>();
let client: QueryClient;
let end: () => void;

beforeEach(() => {
  openPage.mockReset();
  connectSession({ openPeriod });
  endPageLock();
  dropLockReason();
  client = makeQueryClient();
  client.setQueryData(keys.document("TEST"), "CANARY-1");
  client.setQueryData(keys.jobs(), "TEST");
  client.setQueryData(READS["/api/me"], { appState: "OPEN" });
  end = registerStartReactions(client, openPage);
});

afterEach(() => {
  end();
});

async function refusedWith(status: number, code: string): Promise<void> {
  const answer = new Response(JSON.stringify({ code }), {
    status,
    headers: { "Content-Type": "application/problem+json" },
  });
  vi.stubGlobal("fetch", () => Promise.resolve(answer));
  await expect(apiFetch("/api/me", { userAction: false })).rejects.toThrow();
}

it("vault_locked drops the opened data and opens /unlock", async () => {
  const { signal } = openPeriod();
  await refusedWith(423, "vault_locked");
  expect(signal.aborted).toBe(true);
  expect(client.getQueryData(keys.document("TEST"))).toBeUndefined();
  expect(client.getQueryData(keys.jobs())).toBe("TEST");
  expect(lockedPage()).toEqual({ isLocked: true, isSure: true });
  expect(readLockReason()).toBeNull();
  expect(openPage.mock.calls).toEqual([["/unlock"]]);
  // The app asks again for the state of the user.
  expect(client.getQueryState(READS["/api/me"])?.isInvalidated).toBe(true);
});

it("vault_locked at the end of the idle time names this reason", async () => {
  client.setQueryData(READS["/api/me"], {
    appState: "OPEN",
    idleEndsAt: "1970-01-01T00:15:00Z",
    totalEndsAt: "1970-01-01T01:00:00Z",
  });
  await refusedWith(423, "vault_locked");
  expect(readLockReason()).toBe("IDLE");
});

it("login_required drops all data, tells the other tabs once and opens /welcome", async () => {
  const told = vi.fn();
  const otherTab = new BroadcastChannel("docvault");
  otherTab.onmessage = ({ data }: MessageEvent<unknown>) => {
    told(data);
  };
  const { signal } = openPeriod();
  await refusedWith(401, "login_required");
  await refusedWith(401, "login_required");
  await vi.waitFor(() => {
    expect(told.mock.calls).toEqual([[{ type: "logged-out" }]]);
  });
  otherTab.close();
  expect(signal.aborted).toBe(true);
  expect(client.getQueryCache().getAll()).toEqual([]);
  expect(openPage.mock.calls).toEqual([["/welcome"], ["/welcome"]]);
});

it("login_required at a file drops all files that wait", async () => {
  fakeUploads();
  vi.stubGlobal("fetch", () =>
    Promise.resolve(Response.json({ id: "TEST", loginMark: "TEST-mark" })),
  );
  const file = new File(["TEST"], "TEST-1.pdf");
  sendFiles(
    [1, 2, 3, 4].map(() => ({ file, mediaType: "application/pdf" })),
    "TEST-mark",
  );
  await vi.waitFor(() => {
    expect(contentCalls()).toHaveLength(3);
  });
  contentCalls()[0]?.answer(401, { code: "login_required" });
  await vi.waitFor(() => {
    expect(pendingFiles()).toEqual([]);
  });
  // Nobody sends the fourth one with the login of the next user.
  await new Promise((resolve) => setTimeout(resolve));
  expect(contentCalls().map(({ isOver }) => isOver)).toEqual([
    true,
    true,
    true,
  ]);
});

it("another code drops nothing and opens no page", async () => {
  await refusedWith(409, "state_conflict");
  expect(client.getQueryData(keys.document("TEST"))).toBe("CANARY-1");
  expect(openPage).not.toHaveBeenCalled();
});
