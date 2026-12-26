import type { LockDoubt } from "../design/domain/LockState";
import type { LockedPage } from "../session/lockedPage";

/** Undefined: "Locked" is true, or the page has no better word for it. */
export function lockDoubtOf({ call }: LockedPage): LockDoubt | undefined {
  switch (call?.state) {
    case "RUNNING":
      return "locking";
    case "FAILED":
      return "not_sure";
    default:
      return undefined;
  }
}
