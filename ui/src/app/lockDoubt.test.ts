import { expect, it } from "vitest";
import type { LockedPage } from "../session/lockedPage";
import { lockDoubtOf } from "./lockDoubt";

const FAILED = {
  state: "FAILED",
  scope: "THIS",
  isSilent: true,
  openUntil: undefined,
} as const;

it.each<[string, LockedPage, string | undefined, string | undefined]>([
  [
    "this tab calls",
    { isLocked: true, call: { state: "RUNNING" } },
    "OPEN",
    "locking",
  ],
  ["the call failed", { isLocked: true, call: FAILED }, "OPEN", "not_sure"],
  [
    "the server has locked",
    { isLocked: true, call: { state: "DONE" } },
    "OPEN",
    undefined,
  ],
  ["another tab has locked", { isLocked: true }, "OPEN", "not_sure"],
  [
    "another tab has locked, and the server says so",
    { isLocked: true },
    "LOCKED",
    undefined,
  ],
  [
    "another tab has locked, and the only answer is from before the last unlock",
    { isLocked: true },
    undefined,
    "not_sure",
  ],
  ["locked before the page started", { isLocked: false }, "LOCKED", undefined],
])("%s", (_case, page, appState, doubt) => {
  expect(lockDoubtOf(page, appState)).toBe(doubt);
});
