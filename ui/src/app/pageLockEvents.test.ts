import { type QueryClient, QueryObserver } from "@tanstack/react-query";
import { renderHook } from "@testing-library/react";
import { afterEach, beforeEach, expect, it, onTestFinished, vi } from "vitest";
import { holdPolling } from "../api/changes";
import { clearAtLock } from "../api/openedData";
import { makeQueryClient } from "../api/queryClient";
import { keys, READS } from "../api/queryKeys";
import { serverNow } from "../api/serverClock";
import { connectSession } from "../api/sessionPort";
import { endPageLock, lockedPage } from "../session/lockedPage";
import { lockPage } from "../session/lockPage";
import { openPeriod } from "../session/openPeriod";
import { pendingFiles, sendFiles } from "../session/pendingFiles";
import {
  dropDeletionEnd,
  dropLockReason,
  dropStartReason,
  keepDeletionEnd,
  keepReturnPath,
  readDeletionEnd,
  readLockReason,
  readStartReason,
  takeReturnPath,
} from "../session/returnPath";
import { watchConsole } from "../test/watchConsole";
import { loadAgain, openPath } from "./browserPage";
import { useSupportFacts } from "./errors/supportFacts";
import { listenForLocks } from "./pageLockEvents";
import { readTheme, storePreference } from "./preferences";
import { meQuery } from "./startQueries";

vi.mock("../api/changes", { spy: true });
vi.mock("./browserPage", { spy: true });

const ME_PATH = "/api/me";
const ME = READS[ME_PATH];
let client: QueryClient;
let end: () => void;
let otherTab: BroadcastChannel;
let heard: unknown[];

beforeEach(() => {
  endPageLock();
  dropLockReason();
  dropStartReason();
  dropDeletionEnd();
  takeReturnPath([]);
  connectSession({ openPeriod });
  vi.mocked(loadAgain).mockReset().mockReturnValue(undefined);
  vi.mocked(openPath).mockReset().mockReturnValue(undefined);
  window.history.replaceState(null, "", "/documents");
  client = makeQueryClient();
  client.setQueryData(ME, { appState: "OPEN" });
  client.setQueryData(keys.document("TEST"), "CANARY-1");
  end = listenForLocks(client);
  heard = [];
  otherTab = new BroadcastChannel("docvault");
  otherTab.onmessage = ({ data }: MessageEvent<unknown>) => {
    heard.push(data);
  };
});

afterEach(() => {
  end();
  otherTab.close();
});

function record(): unknown {
  return client.getQueryData(keys.document("TEST"));
}

it("a lock in another tab empties this one, and is not sent again", async () => {
  const { signal } = openPeriod();
  otherTab.postMessage({ type: "locked" });
  await vi.waitFor(() => {
    expect(lockedPage()).toEqual({ isLocked: true });
  });
  expect(record()).toBeUndefined();
  expect(signal.aborted).toBe(true);

  // The second one must not stop a call that runs now.
  const next = openPeriod();
  otherTab.postMessage({ type: "locked" });
  otherTab.postMessage({ type: "opened" });
  await vi.waitFor(() => {
    expect(lockedPage()).toEqual({ isLocked: false });
  });
  expect(next.signal.aborted).toBe(false);
  expect(client.getQueryState(ME)?.isInvalidated).toBe(true);
  expect(heard).toEqual([]);
});

it("a lock right after an unlock counts, although the old answer still says LOCKED", async () => {
  client.setQueryData(ME, { appState: "LOCKED" });
  otherTab.postMessage({ type: "opened" });
  otherTab.postMessage({ type: "locked" });
  await vi.waitFor(() => {
    expect(lockedPage()).toEqual({ isLocked: true });
  });
  expect(record()).toBeUndefined();
});

it("an unlock in another tab that this tab did not wait for takes the opened data away", async () => {
  // This tab has missed a lock. The person who unlocked can be another one.
  const { signal } = openPeriod();
  otherTab.postMessage({ type: "opened" });
  await vi.waitFor(() => {
    expect(record()).toBeUndefined();
  });
  expect(signal.aborted).toBe(true);
  // The page is not locked: it reads its data again, with the login of now.
  expect(lockedPage()).toEqual({ isLocked: false });
  expect(client.getQueryState(ME)?.isInvalidated).toBe(true);
  expect(loadAgain).not.toHaveBeenCalled();
});

it("another login, seen only in the answer of the service, takes the opened data of the login before away", () => {
  client.setQueryData(ME, { appState: "OPEN", loginMark: "TEST-mark-a" });
  // The same login again, for example after a poll.
  client.setQueryData(ME, { appState: "OPEN", loginMark: "TEST-mark-a" });
  expect(record()).toBe("CANARY-1");

  const { signal } = openPeriod();
  client.setQueryData(ME, { appState: "OPEN", loginMark: "TEST-mark-b" });
  expect(record()).toBeUndefined();
  // A late answer for the login before is thrown away.
  expect(signal.aborted).toBe(true);
  expect(lockedPage()).toEqual({ isLocked: false });
});

it("an answer without a mark is no other login", () => {
  client.setQueryData(ME, { appState: "OPEN", loginMark: "TEST-mark-a" });
  const { signal } = openPeriod();
  client.setQueryData(ME, { appState: "LOCKED" });
  client.setQueryData(ME, { appState: "OPEN", loginMark: "TEST-mark-a" });
  expect(signal.aborted).toBe(false);
  expect(record()).toBe("CANARY-1");
});

it("a lock in another tab at the end of the idle time names this reason", async () => {
  client.setQueryData(ME, {
    appState: "OPEN",
    idleEndsAt: "1970-01-01T00:15:00Z",
    totalEndsAt: "1970-01-01T01:00:00Z",
  });
  otherTab.postMessage({ type: "locked" });
  await vi.waitFor(() => {
    expect(lockedPage().isLocked).toBe(true);
  });
  expect(readLockReason()).toBe("IDLE");
});

it("a lock in another tab one second before the end has no reason", async () => {
  client.setQueryData(ME, {
    appState: "OPEN",
    idleEndsAt: new Date(serverNow() + 1_000).toISOString(),
    totalEndsAt: new Date(serverNow() + 60_000).toISOString(),
  });
  otherTab.postMessage({ type: "locked" });
  await vi.waitFor(() => {
    expect(lockedPage().isLocked).toBe(true);
  });
  expect(readLockReason()).toBeNull();
});

it("a tab that does not know the user yet locks too", async () => {
  client.removeQueries({ queryKey: ME });
  otherTab.postMessage({ type: "locked" });
  await vi.waitFor(() => {
    expect(lockedPage()).toEqual({ isLocked: true });
  });
});

it("one single message asks the service, and its answer ends the wait for the names", async () => {
  // As the page that is open: its query is in use, so the browser asks at once.
  const page = new QueryObserver(client, meQuery);
  const stop = page.subscribe(() => undefined);
  const asked: string[] = [];
  vi.stubGlobal("fetch", (address: string) => {
    asked.push(address);
    return Promise.resolve(
      Response.json({ appState: "LOCKED", roles: [], version: "TEST" }),
    );
  });
  otherTab.postMessage({ type: "locked" });
  await vi.waitFor(() => {
    expect(openPeriod().mayRead).toBeUndefined();
    expect(lockedPage().isLocked).toBe(true);
    expect(asked).toEqual([ME_PATH]);
  });
  stop();
});

it("a logout says nothing to a tab without a login", async () => {
  client.setQueryData(ME, { appState: "ANONYMOUS" });
  otherTab.postMessage({ type: "logged-out" });
  storePreference("theme", "light");
  otherTab.postMessage({ type: "preferences" });
  await vi.waitFor(() => {
    expect(document.documentElement.dataset["theme"]).toBe("light");
  });
  expect(openPath).not.toHaveBeenCalled();
  expect(loadAgain).not.toHaveBeenCalled();
});

it("an answer without a login tells the other tabs", async () => {
  vi.stubGlobal("fetch", () =>
    Promise.resolve(
      Response.json({ appState: "ANONYMOUS", roles: [], version: "TEST" }),
    ),
  );
  // A page that knows a login reacts as after "login_required" (loginEnd.test.tsx).
  client.removeQueries({ queryKey: ME });
  await client.query({ ...meQuery, staleTime: 0 });
  await vi.waitFor(() => {
    expect(heard).toEqual([{ type: "logged-out" }]);
  });
});

it.each([
  ["USER_LOCK", [{ type: "locked" }]],
  ["LOGOUT", [{ type: "logged-out" }]],
] as const)("%s tells the other tabs", async (cause, messages) => {
  lockPage(client, cause);
  expect(record()).toBeUndefined();
  await vi.waitFor(() => {
    expect(heard).toEqual(messages);
  });
});

class TestStepError extends Error {
  override readonly name = "TestStepError";
}

/** Until the end of the test, one part of the app cannot clear its data. Returns the part after it. */
function breakOneStep() {
  const next = vi.fn();
  onTestFinished(
    clearAtLock(() => {
      throw new TestStepError("CANARY-2");
    }),
  );
  onTestFinished(clearAtLock(next));
  return next;
}

it("a step that fails stops no other step of a lock", async () => {
  const lines = watchConsole();
  const next = breakOneStep();
  const { signal } = openPeriod();
  lockPage(client, "USER_LOCK");
  expect(next).toHaveBeenCalledOnce();
  expect(signal.aborted).toBe(true);
  expect(record()).toBeUndefined();
  expect(lockedPage()).toEqual({ isLocked: true });
  await vi.waitFor(() => {
    expect(heard).toEqual([{ type: "locked" }]);
  });
  const { result } = renderHook(useSupportFacts);
  expect(result.current.lastError?.name).toBe("TestStepError");
  expect(JSON.stringify(result.current)).not.toContain("CANARY");
  expect(lines).toEqual([]);
});

it.each(["SETUP", "NO_VAULT", "CLOSING"])(
  "in %s there is no open vault to lock",
  (appState) => {
    client.setQueryData(ME, { appState });
    lockPage(client, "USER_LOCK");
    expect(lockedPage()).toEqual({ isLocked: false });
    expect(record()).toBeUndefined();
  },
);

it("a logout in another tab opens the welcome page without the wanted page", async () => {
  keepReturnPath("/documents", ["/documents"]);
  // It has no end, so the file is still on its way.
  vi.stubGlobal("fetch", () => new Promise(() => undefined));
  const file = new File(["TEST"], "TEST-1.pdf");
  sendFiles([{ file, mediaType: "application/pdf" }], "TEST-mark");
  otherTab.postMessage({ type: "logged-out" });
  await vi.waitFor(() => {
    expect(openPath).toHaveBeenCalledExactlyOnceWith("/welcome");
  });
  expect(record()).toBeUndefined();
  expect(pendingFiles()).toEqual([]);
  expect(takeReturnPath(["/documents"])).toBeNull();
  expect(readStartReason()).toBe("LOGIN_ENDED");
});

it("another tab sees the end of the login first, and this one still knows of its deletion", async () => {
  keepDeletionEnd("UNKNOWN", "TEST-a");
  otherTab.postMessage({ type: "logged-out" });
  await vi.waitFor(() => {
    expect(openPath).toHaveBeenCalledExactlyOnceWith("/welcome");
  });
  expect(readDeletionEnd()).toBe("UNKNOWN");
});

it("another login has nothing to do with the deletion of the login before", () => {
  client.setQueryData(ME, { appState: "OPEN", loginMark: "TEST-a" });
  keepDeletionEnd("UNKNOWN", "TEST-a");
  client.setQueryData(ME, { appState: "LOCKED", loginMark: "TEST-a" });
  expect(readDeletionEnd()).toBe("UNKNOWN");
  client.setQueryData(ME, { appState: "OPEN", loginMark: "TEST-b" });
  expect(readDeletionEnd()).toBeNull();
});

it("a logout in another tab holds the polling before the page changes", async () => {
  const steps: string[] = [];
  vi.mocked(holdPolling).mockImplementationOnce(() => {
    steps.push("polling held");
    return () => undefined;
  });
  openPeriod().signal.addEventListener("abort", () => {
    steps.push("calls stopped");
  });
  vi.mocked(openPath).mockImplementation((path) => {
    steps.push(path);
  });
  otherTab.postMessage({ type: "logged-out" });
  await vi.waitFor(() => {
    expect(steps).toEqual(["polling held", "calls stopped", "/welcome"]);
  });
});

it("a page for everybody stays after a logout in another tab", async () => {
  window.history.replaceState(null, "", "/privacy");
  otherTab.postMessage({ type: "logged-out" });
  await vi.waitFor(() => {
    expect(loadAgain).toHaveBeenCalledOnce();
  });
  expect(openPath).not.toHaveBeenCalled();
  expect(readStartReason()).toBeNull();
});

it("the welcome page keeps the reason when it is loaded again", async () => {
  window.history.replaceState(null, "", "/welcome");
  otherTab.postMessage({ type: "logged-out" });
  await vi.waitFor(() => {
    expect(loadAgain).toHaveBeenCalledOnce();
  });
  expect(readStartReason()).toBe("LOGIN_ENDED");
});

it.each(["/privacy", "/welcome"])(
  "%s without a known user does nothing at a logout",
  async (path) => {
    window.history.replaceState(null, "", path);
    client.removeQueries({ queryKey: ME });
    otherTab.postMessage({ type: "logged-out" });
    // The next message proves that the first one was heard.
    otherTab.postMessage({ type: "locked" });
    await vi.waitFor(() => {
      expect(lockedPage().isLocked).toBe(true);
    });
    expect(loadAgain).not.toHaveBeenCalled();
    expect(readStartReason()).toBeNull();
  },
);

it("takes the theme of another tab, and ignores an unknown message", async () => {
  otherTab.postMessage("TEST");
  otherTab.postMessage({ type: "TEST" });
  storePreference("theme", "dark");
  otherTab.postMessage({ type: "preferences" });
  await vi.waitFor(() => {
    expect(document.documentElement.dataset["theme"]).toBe("dark");
  });
  expect(readTheme()).toBe("dark");
  expect(record()).toBe("CANARY-1");
});

function go(type: "pagehide" | "pageshow", persisted: boolean): void {
  const event = new Event(type);
  Object.assign(event, { persisted });
  window.dispatchEvent(event);
}

it("a page that the browser keeps is empty, and it is loaded again at Back", () => {
  go("pagehide", false);
  go("pageshow", false);
  expect(record()).toBe("CANARY-1");
  expect(loadAgain).not.toHaveBeenCalled();
  go("pagehide", true);
  expect(record()).toBeUndefined();
  expect(lockedPage()).toEqual({ isLocked: false, isAway: true });
  go("pageshow", true);
  expect(loadAgain).toHaveBeenCalledOnce();
});

it("a page that the browser keeps is empty, also when one step fails", () => {
  const next = breakOneStep();
  go("pagehide", true);
  expect(next).toHaveBeenCalledOnce();
  expect(record()).toBeUndefined();
  expect(lockedPage()).toEqual({ isLocked: false, isAway: true });
});
