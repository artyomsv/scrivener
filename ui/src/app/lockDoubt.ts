import type { LockDoubt } from "../design/domain/LockState";
import { type LockedPage, useLockedPage } from "../session/lockedPage";

/** Undefined: "Locked" is true. */
export function lockDoubtOf({
  isLocked,
  isSure,
  call,
}: LockedPage): LockDoubt | undefined {
  switch (call?.state) {
    case "RUNNING":
      return "locking";
    case "FAILED":
      return "not_sure";
    case "DONE":
      return undefined;
    case undefined:
      // Another tab has locked, and only the service knows if its call was good.
      return isLocked && isSure !== true ? "not_sure" : undefined;
  }
}

export function useLockDoubt(): LockDoubt | undefined {
  return lockDoubtOf(useLockedPage());
}
