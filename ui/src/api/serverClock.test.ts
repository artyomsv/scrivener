import { afterEach, beforeEach, expect, it, vi } from "vitest";
import { noteServerTime, serverNow } from "./serverClock";

beforeEach(() => {
  vi.useFakeTimers({ now: 60_000 });
});

afterEach(() => {
  noteServerTime(new Date().toUTCString());
  vi.useRealTimers();
});

it("goes on from the time of the last answer", () => {
  noteServerTime("Thu, 01 Jan 1970 00:00:10 GMT");
  expect(serverNow()).toBe(10_000);
  vi.advanceTimersByTime(5_000);
  expect(serverNow()).toBe(15_000);
});

it("keeps the last time after an answer without one", () => {
  noteServerTime("Thu, 01 Jan 1970 00:00:10 GMT");
  noteServerTime(null);
  noteServerTime("TEST");
  expect(serverNow()).toBe(10_000);
});

it("a clock that somebody sets back gives no more time", () => {
  noteServerTime("Thu, 01 Jan 1970 00:00:10 GMT");
  vi.advanceTimersByTime(5_000);
  vi.setSystemTime(0);
  expect(serverNow()).toBe(15_000);
});

it("counts the time of a sleep, in which the timers stand still", () => {
  noteServerTime("Thu, 01 Jan 1970 00:00:10 GMT");
  vi.setSystemTime(Date.now() + 5_000);
  expect(serverNow()).toBe(15_000);
});
