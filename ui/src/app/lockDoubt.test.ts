import { expect, it } from "vitest";
import type { LockedPage } from "../session/lockedPage";
import { lockDoubtOf } from "./lockDoubt";

const FAILED = {
  state: "FAILED",
  scope: "THIS",
  isSilent: true,
  openUntil: undefined,
} as const;

it.each<[string, LockedPage, string | undefined]>([
  ["this tab calls", { isLocked: true, call: { state: "RUNNING" } }, "locking"],
  ["the call failed", { isLocked: true, call: FAILED }, "not_sure"],
  [
    "the server has locked",
    { isLocked: true, call: { state: "DONE" } },
    undefined,
  ],
  ["another tab has locked", { isLocked: true }, "not_sure"],
  [
    "another tab has locked, and the server says so",
    { isLocked: true, isSure: true },
    undefined,
  ],
  ["locked before the page started", { isLocked: false }, undefined],
])("%s", (_case, page, doubt) => {
  expect(lockDoubtOf(page)).toBe(doubt);
});
