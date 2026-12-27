import { afterEach, beforeEach, expect, it, vi } from "vitest";
import { apiFetch } from "../api/apiFetch";
import { makeQueryClient } from "../api/queryClient";
import { keys, READS } from "../api/queryKeys";
import { connectSession } from "../api/sessionPort";
import { noteServerTime } from "../api/serverClock";
import {
  endPageLock,
  lockCallEnd,
  lockedPage,
  setLockedPage,
} from "../session/lockedPage";
import { openPeriod } from "../session/openPeriod";
import { readLockReason } from "../session/returnPath";
import { lockNow } from "./lockNow";
import { meQuery, publicConfigQuery } from "./startQueries";

const ME = READS["/api/me"];
let heard: unknown[];
let otherTab: BroadcastChannel;

beforeEach(() => {
  connectSession({ openPeriod });
  endPageLock();
  heard = [];
  otherTab = new BroadcastChannel("docvault");
  otherTab.onmessage = ({ data }: MessageEvent<unknown>) => {
    heard.push(data);
  };
});

afterEach(() => {
  vi.useRealTimers();
  otherTab.close();
  noteServerTime(new Date().toUTCString());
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

function openClient(times: object = {}) {
  const client = makeQueryClient();
  client.setQueryData(ME, { appState: "OPEN", roles: [], ...times });
  return client;
}

/** The server answers when the test says so. */
function slowServer() {
  const { promise, resolve, reject } = Promise.withResolvers<Response>();
  // A test can lose the call before it starts.
  promise.catch(() => undefined);
  // As a browser: the end of the call is an error at once.
  vi.stubGlobal(
    "fetch",
    (_address: string, { signal }: RequestInit) =>
      new Promise((done, fail) => {
        promise.then(done, fail);
        signal?.addEventListener("abort", () => {
          fail(new DOMException("TEST", "AbortError"));
        });
      }),
  );
  return {
    lock: () => {
      resolve(new Response(null, { status: 204 }));
    },
    lose: () => {
      reject(new TypeError("TEST"));
    },
  };
}

function refuse(status: number, code: string): void {
  vi.stubGlobal("fetch", () =>
    Promise.resolve(
      new Response(JSON.stringify({ code }), {
        status,
        headers: { "Content-Type": "application/problem+json" },
      }),
    ),
  );
}

it("only the answer of the server says that the vault is locked", async () => {
  const server = slowServer();
  const lock = lockNow(openClient());
  expect(lockedPage()).toEqual({ isLocked: true, call: { state: "RUNNING" } });
  expect(readLockReason()).toBeNull();
  server.lock();
  await lock;
  expect(lockedPage()).toEqual({ isLocked: true, call: { state: "DONE" } });
  expect(readLockReason()).toBe("USER_LOCK");
});

it("tells the other tabs before the call and after it", async () => {
  const server = slowServer();
  const lock = lockNow(openClient());
  await vi.waitFor(() => {
    expect(heard).toEqual([{ type: "locked" }]);
  });
  server.lock();
  await lock;
  await vi.waitFor(() => {
    expect(heard).toEqual([{ type: "locked" }, { type: "locked" }]);
  });
});

it("tells the other tabs again after a lost call", async () => {
  const server = slowServer();
  const lock = lockNow(openClient());
  server.lose();
  await expect(lock).rejects.toMatchObject({ code: "network" });
  await vi.waitFor(() => {
    expect(heard).toEqual([{ type: "locked" }, { type: "locked" }]);
  });
});

it("without an answer for 10 seconds, nobody knows if the vault is locked", async () => {
  vi.useFakeTimers();
  slowServer();
  const lock = lockNow(openClient());
  const end = expect(lock).rejects.toMatchObject({ code: "network" });
  await vi.advanceTimersByTimeAsync(9_999);
  expect(lockedPage().call).toEqual({ state: "RUNNING" });
  await vi.advanceTimersByTimeAsync(1);
  await end;
  expect(lockedPage()).toEqual({
    isLocked: true,
    call: {
      state: "FAILED",
      scope: "THIS",
      isSilent: true,
      openUntil: undefined,
    },
  });
  expect(readLockReason()).toBeNull();
});

it("an error of the server is not silence", async () => {
  refuse(500, "internal_error");
  await expect(lockNow(openClient())).rejects.toThrow();
  expect(lockedPage().call).toMatchObject({
    state: "FAILED",
    isSilent: false,
  });
});

it("a lost call says nothing above a vault that is open again", async () => {
  const server = slowServer();
  const lock = lockNow(openClient());
  // Another tab has unlocked.
  endPageLock();
  server.lose();
  await expect(lock).rejects.toThrow();
  expect(lockedPage()).toEqual({ isLocked: false });
});

it("a late answer has deleted the cookie of a new session, so the page locks again", async () => {
  const server = slowServer();
  const client = openClient();
  const lock = lockNow(client);
  endPageLock();
  client.setQueryData(keys.document("TEST"), "CANARY-1");
  server.lock();
  await lock;
  expect(lockedPage()).toEqual({ isLocked: true, isSure: true });
  expect(client.getQueryData(keys.document("TEST"))).toBeUndefined();
});

it("a second lock stops the first call, and only the second one counts", async () => {
  slowServer();
  const client = openClient();
  const first = expect(lockNow(client)).rejects.toMatchObject({
    name: "AbortError",
  });
  const server = slowServer();
  const second = lockNow(client, "ALL");
  await first;
  expect(lockedPage().call).toEqual({ state: "RUNNING" });
  server.lock();
  await second;
  expect(lockedPage().call).toEqual({ state: "DONE" });
});

it("reads no opened data until the service says that the vault is locked", async () => {
  const client = openClient();
  const asked: string[] = [];
  let appState = "OPEN";
  vi.stubGlobal("fetch", (address: string) => {
    asked.push(address);
    return Promise.resolve(
      address === "/api/vault/lock"
        ? new Response(null, { status: 500 })
        : Response.json({ appState, roles: [], version: "TEST" }),
    );
  });
  await expect(lockNow(client)).rejects.toThrow();
  const vault = apiFetch("/api/vault", { userAction: false });
  await client.query({ ...meQuery, staleTime: 0 });
  expect(asked).toEqual(["/api/vault/lock", "/api/me"]);
  appState = "LOCKED";
  await client.query({ ...meQuery, staleTime: 0 });
  await vault;
  expect(asked).toEqual([
    "/api/vault/lock",
    "/api/me",
    "/api/me",
    "/api/vault",
  ]);
});

it("an unlock waits for the end of the lock call", async () => {
  await lockCallEnd();
  setLockedPage({ isLocked: true, call: { state: "RUNNING" } });
  const over = vi.fn();
  const wait = lockCallEnd().then(over);
  await Promise.resolve();
  expect(over).not.toHaveBeenCalled();
  setLockedPage({ isLocked: true, call: { state: "DONE" } });
  await wait;
  expect(over).toHaveBeenCalledOnce();
});

it.each([
  ["1970-01-01T00:40:00.000Z", undefined, "1970-01-01T00:15:00.000Z"],
  ["1970-01-01T00:40:00.000Z", 300, "1970-01-01T00:05:00.000Z"],
  ["1970-01-01T00:10:00.000Z", undefined, "1970-01-01T00:10:00.000Z"],
])(
  "total end %s, idle time %s: the vault can stay open until %s",
  async (totalEndsAt, idleSeconds, openUntil) => {
    // The clock of the device is a day wrong, and the answer has the time of the server.
    vi.useFakeTimers({ now: 86_400_000 });
    noteServerTime("Thu, 01 Jan 1970 00:00:00 GMT");
    slowServer().lose();
    // The idle end that the page knows is old: another tab or a call has moved it.
    const client = openClient({
      idleEndsAt: "1970-01-01T00:01:00.000Z",
      totalEndsAt,
    });
    if (idleSeconds !== undefined) {
      client.setQueryData(publicConfigQuery.queryKey, {
        appName: "TEST",
        features: [],
        languages: [],
        version: "TEST",
        limits: {
          fileBytes: 0,
          filePages: 0,
          filesPerUpload: 0,
          idleSeconds,
          parallelUploads: 0,
          totalSeconds: 0,
          warningSeconds: 0,
        },
      });
    }
    await expect(lockNow(client)).rejects.toThrow();
    expect(lockedPage().call).toMatchObject({ scope: "THIS", openUntil });
  },
);

it("for all devices it names no time", async () => {
  slowServer().lose();
  const client = openClient({ totalEndsAt: "1970-01-01T00:10:00.000Z" });
  await expect(lockNow(client, "ALL")).rejects.toThrow();
  expect(lockedPage().call).toMatchObject({
    scope: "ALL",
    openUntil: undefined,
  });
});

it("without a login there is nothing that stays open", async () => {
  refuse(401, "login_required");
  await expect(lockNow(openClient())).rejects.toThrow();
  expect(lockedPage().call).toBeUndefined();
});
