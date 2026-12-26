import type { LockDoubt } from "../design/domain/LockState";
import type { LockedPage } from "../session/lockedPage";

/**
 * Undefined: "Locked" is true.
 *
 * @param appState of the last answer of the service, and not what the page shows for it (useHold)
 */
export function lockDoubtOf(
  { isLocked, call }: LockedPage,
  appState: string | undefined,
): LockDoubt | undefined {
  switch (call?.state) {
    case "RUNNING":
      return "locking";
    case "FAILED":
      return "not_sure";
    case "DONE":
      return undefined;
    case undefined:
      // Another tab has locked, and only the service knows if its call was good.
      return isLocked && appState === "OPEN" ? "not_sure" : undefined;
  }
}
