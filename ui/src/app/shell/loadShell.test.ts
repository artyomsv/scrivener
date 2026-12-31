import { act, renderHook } from "@testing-library/react";
import { expect, it, vi } from "vitest";
import { useLoadedShell } from "./loadShell";

const gate = vi.hoisted(() => Promise.withResolvers<undefined>());
vi.mock(import("./shellParts"), async (importOriginal) => {
  await gate.promise;
  return importOriginal();
});

it("a file that hangs counts as missing after 30 seconds, and the hook still gives a late one", async () => {
  vi.useFakeTimers({ toFake: ["setTimeout", "clearTimeout"] });
  const { result } = renderHook(() => useLoadedShell(true));
  act(() => {
    vi.advanceTimersByTime(29_999);
  });
  expect(result.current).toEqual({});
  act(() => {
    vi.advanceTimersByTime(1);
  });
  expect(result.current).toEqual({ isMissing: true });
  vi.useRealTimers();

  gate.resolve(undefined);
  await vi.waitFor(() => {
    expect(result.current.parts?.SideNavigation).toBeDefined();
  });
  expect(result.current.isMissing).toBeUndefined();
});
