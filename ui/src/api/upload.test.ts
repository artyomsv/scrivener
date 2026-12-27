import { beforeEach, expect, it, vi } from "vitest";
import { contentCalls, fakeUploads } from "../test/fakeUploads";
import { connectSession } from "./sessionPort";
import { hasArrived, sendContent } from "./upload";

const FILE = new File(["TEST"], "CANARY-name.pdf");
const PATH = "/api/uploads/TEST-upload/content";
let period: AbortController;
let caller: AbortController;
let progress: number[];

beforeEach(() => {
  vi.useFakeTimers();
  fakeUploads();
  period = new AbortController();
  caller = new AbortController();
  progress = [];
  connectSession({ openPeriod: () => ({ number: 1, signal: period.signal }) });
  return () => {
    vi.useRealTimers();
  };
});

function start() {
  const end = sendContent({
    uploadId: "TEST-upload",
    file: FILE,
    signal: caller.signal,
    onProgress: (sentBytes) => progress.push(sentBytes),
  });
  // A test looks at the end later. Until then, a fault is no error of the test.
  end.catch(() => undefined);
  const call = contentCalls()[0];
  if (call === undefined) throw new Error("There was no PUT");
  return { end, call };
}

it("FR-20: sends the file itself with our headers, and says how far it is", async () => {
  const { end, call } = start();
  expect(`${call.method} ${call.address}`).toBe(`PUT ${PATH}`);
  // Not a copy in memory.
  expect(call.body).toBe(FILE);
  expect(Object.fromEntries(call.headers)).toEqual({
    "content-type": "application/octet-stream",
    "x-docvault-request": "1",
    "x-requested-with": "JavaScript",
  });
  call.move(1);
  call.move(4);
  expect(progress).toEqual([1, 4]);
  call.answer(200, { id: "TEST-upload" });
  await expect(end).resolves.toEqual({ id: "TEST-upload" });
});

it("gives a refusal with its code and its pause", async () => {
  const { end, call } = start();
  call.answer(429, { code: "too_many_requests" }, { "Retry-After": "5" });
  await expect(end).rejects.toMatchObject({
    code: "too_many_requests",
    retryAfterSeconds: 5,
    method: "PUT",
  });
});

it("a broken line and an answer of another address are no connection", async () => {
  const broken = start();
  broken.call.lose();
  await expect(broken.end).rejects.toMatchObject({ code: "network" });

  fakeUploads();
  const moved = start();
  moved.call.answer(200, {}, {}, "/TEST-login");
  await expect(moved.end).rejects.toMatchObject({ code: "network" });
});

it.each([
  ["a lock", () => period],
  ["the person", () => caller],
])("%s stops it at once", async (_title, who) => {
  const { end, call } = start();
  who().abort();
  expect(call.isOver).toBe(true);
  await expect(end).rejects.toMatchObject({ name: "AbortError" });
});

it("cuts no long upload, only one that does not move for 2 minutes", async () => {
  const { end, call } = start();
  for (let minute = 1; minute <= 14; minute += 1) {
    vi.advanceTimersByTime(60_000);
    call.move(minute);
  }
  vi.advanceTimersByTime(119_999);
  expect(call.isOver).toBe(false);
  vi.advanceTimersByTime(1);
  expect(call.isOver).toBe(true);
  await expect(end).rejects.toMatchObject({ code: "network" });
});

it("cuts a call that never moved", async () => {
  const { end, call } = start();
  vi.advanceTimersByTime(119_999);
  expect(call.isOver).toBe(false);
  vi.advanceTimersByTime(1);
  expect(call.isOver).toBe(true);
  await expect(end).rejects.toMatchObject({ code: "network" });
});

it("a deleted upload has not arrived, and another error says nothing", async () => {
  function refuse(status: number, code: string): void {
    const headers = { "Content-Type": "application/problem+json" };
    vi.stubGlobal("fetch", () =>
      Promise.resolve(Response.json({ code }, { status, headers })),
    );
  }
  refuse(404, "not_found");
  await expect(hasArrived("TEST-upload", caller.signal)).resolves.toBe(false);
  refuse(503, "service_unavailable");
  await expect(hasArrived("TEST-upload", caller.signal)).rejects.toMatchObject({
    code: "service_unavailable",
  });
});

it.each([
  ["RECEIVING", false],
  ["STORED", true],
  ["READING", true],
])("an upload that is %s has arrived: %s", async (readingState, expected) => {
  vi.stubGlobal("fetch", () =>
    Promise.resolve(Response.json({ readingState })),
  );
  await expect(hasArrived("TEST-upload", caller.signal)).resolves.toBe(
    expected,
  );
});
