import type { QueryClient } from "@tanstack/react-query";
import { afterEach, beforeEach, expect, it, vi } from "vitest";
import { connection, pollNow, startPolling } from "../api/changes";
import { makeQueryClient } from "../api/queryClient";
import { READS } from "../api/queryKeys";
import { connectSession } from "../api/sessionPort";
import { endPageLock } from "../session/lockedPage";
import { dropStartReason } from "../session/returnPath";
import { openPath } from "./browserPage";
import { logOut } from "./logOut";

vi.mock("./browserPage", { spy: true });

let client: QueryClient;
let steps: string[];
let stop: () => void;

beforeEach(async () => {
  vi.useFakeTimers();
  endPageLock();
  steps = [];
  // This period never ends. So only the logout itself can stop the poll.
  const { signal: never } = new AbortController();
  connectSession({ openPeriod: () => ({ number: 1, signal: never }) });
  vi.stubGlobal(
    "fetch",
    (_address: string, { signal }: RequestInit) =>
      new Promise((_, fail) => {
        steps.push("poll");
        signal?.addEventListener("abort", () => {
          steps.push("poll stopped");
          fail(new DOMException("TEST", "AbortError"));
        });
      }),
  );
  vi.mocked(openPath)
    .mockReset()
    .mockImplementation((path) => {
      steps.push(path);
    });
  client = makeQueryClient();
  client.setQueryData(READS["/api/me"], { appState: "NO_VAULT" });
  stop = startPolling(client, vi.fn());
  await vi.advanceTimersByTimeAsync(0);
});

afterEach(() => {
  stop();
  // The end of the hold, so that the next test starts without one.
  vi.runOnlyPendingTimers();
  vi.useRealTimers();
  dropStartReason();
});

it("stops the poll first, then opens the logout, and starts no other poll", async () => {
  logOut(client);
  pollNow();
  document.dispatchEvent(new Event("visibilitychange"));
  await vi.advanceTimersByTimeAsync(19_999);
  expect(steps).toEqual(["poll", "poll stopped", "/api/auth/logout"]);
  expect(connection().isLost).toBe(false);
});

it("asks again when the logout has failed and the page is still there", async () => {
  logOut(client);
  await vi.advanceTimersByTimeAsync(20_000);
  expect(steps).toEqual(["poll", "poll stopped", "/api/auth/logout", "poll"]);
});
