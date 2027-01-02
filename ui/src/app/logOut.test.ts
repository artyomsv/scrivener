import type { QueryClient } from "@tanstack/react-query";
import { afterEach, beforeEach, expect, it, vi } from "vitest";
import { connection, holdPolling, pollNow, startPolling } from "../api/changes";
import { makeQueryClient } from "../api/queryClient";
import { READS } from "../api/queryKeys";
import { connectSession } from "../api/sessionPort";
import { endPageLock } from "../session/lockedPage";
import { pendingFiles, sendFiles } from "../session/pendingFiles";
import {
  dropStartReason,
  keepDeletionEnd,
  readDeletionEnd,
  readStartReason,
} from "../session/returnPath";
import { openPath } from "./browserPage";
import { logOut } from "./logOut";
import { holdActivity, watchActivity } from "./watchActivity";

vi.mock("../api/changes", { spy: true });
vi.mock("./browserPage", { spy: true });
vi.mock("./watchActivity", { spy: true });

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
  // A test that fails must not leave its hold for the next test.
  for (const hold of [holdPolling, holdActivity]) {
    for (const result of vi.mocked(hold).mock.results) {
      if (result.type === "return") result.value();
    }
  }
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

it("drops the files that were not sent", () => {
  const file = new File(["TEST"], "TEST-1.pdf");
  sendFiles([{ file, mediaType: "application/pdf" }], "TEST-mark");
  expect(pendingFiles()).toHaveLength(1);
  logOut(client);
  expect(pendingFiles()).toEqual([]);
});

it("forgets a deletion without a known end: the next person must not read of it", () => {
  keepDeletionEnd("UNKNOWN", "TEST-mark");
  logOut(client);
  expect(readDeletionEnd()).toBeNull();
});

it("says why the person is on the welcome page", () => {
  logOut(client);
  expect(readStartReason()).toBe("LOGGED_OUT");
  logOut(client, "ACCOUNT_DELETED");
  expect(readStartReason()).toBe("ACCOUNT_DELETED");
});

it("asks again when the logout has failed and the page is still there", async () => {
  logOut(client);
  await vi.advanceTimersByTimeAsync(20_000);
  expect(steps).toEqual(["poll", "poll stopped", "/api/auth/logout", "poll"]);
});

it("stops the activity call of the set-up too", async () => {
  client.setQueryData(READS["/api/me"], {
    appState: "SETUP",
    idleEndsAt: "1970-01-01T00:15:00Z",
  });
  let hear: (event: Event) => void = () => undefined;
  const listen = vi
    .spyOn(window, "addEventListener")
    .mockImplementation(
      (_name: string, listener: EventListenerOrEventListenerObject) => {
        if (typeof listener === "function") hear = listener;
      },
    );
  const end = watchActivity(client);
  listen.mockRestore();
  // A script cannot make an event that is trusted, so the test calls the listener itself.
  hear({ isTrusted: true } as Event);
  await vi.advanceTimersByTimeAsync(0);
  steps = [];
  logOut(client);
  expect(steps).toEqual(["poll stopped", "poll stopped", "/api/auth/logout"]);
  end();
});
