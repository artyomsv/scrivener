import { fireEvent, renderHook } from "@testing-library/react";
import { afterEach, beforeEach, expect, it, vi } from "vitest";
import { useAfterPress } from "./useAfterPress";

beforeEach(() => {
  vi.useFakeTimers();
});

afterEach(() => {
  vi.useRealTimers();
});

it("runs a task at once when nobody presses", () => {
  const { result } = renderHook(useAfterPress);
  const task = vi.fn();
  result.current(task);
  expect(task).toHaveBeenCalledOnce();
});

it("keeps each task until the press is over", () => {
  const { result } = renderHook(useAfterPress);
  const done: string[] = [];
  fireEvent.pointerDown(document.body);
  result.current(() => done.push("TEST first"));
  result.current(() => done.push("TEST second"));
  // Only a field has lost the focus, not the window.
  fireEvent.blur(document.body);
  vi.runAllTimers();
  expect(done).toEqual([]);
  fireEvent.pointerUp(document.body);
  vi.runAllTimers();
  expect(done).toEqual(["TEST first", "TEST second"]);
});

it.each<[string, () => void]>([
  ["a key", () => fireEvent.keyDown(document.body, { key: "Tab" })],
  ["another window", () => fireEvent.blur(window)],
])("%s ends a press whose end got lost", (_, end) => {
  const { result } = renderHook(useAfterPress);
  const task = vi.fn();
  fireEvent.pointerDown(document.body);
  result.current(task);
  end();
  vi.runAllTimers();
  expect(task).toHaveBeenCalledOnce();
  result.current(task);
  expect(task).toHaveBeenCalledTimes(2);
});
