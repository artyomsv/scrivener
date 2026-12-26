import { useQueryClient } from "@tanstack/react-query";
import { useCallback, useSyncExternalStore } from "react";
import type { LockDoubt } from "../design/domain/LockState";
import { type LockedPage, useLockedPage } from "../session/lockedPage";
import { meQuery } from "./startQueries";

/**
 * Undefined: "Locked" is true.
 *
 * @param appState of the last answer of the service, and not what the page shows for it (useHold).
 *     Undefined: nobody knows it, or the answer is from before the last unlock.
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
      return isLocked && (appState === undefined || appState === "OPEN")
        ? "not_sure"
        : undefined;
  }
}

export function useLockDoubt(): LockDoubt | undefined {
  const client = useQueryClient();
  const watch = useCallback(
    (tell: () => void) => client.getQueryCache().subscribe(tell),
    [client],
  );
  const appState = useSyncExternalStore(watch, () => {
    const state = client.getQueryState(meQuery.queryKey);
    return state?.isInvalidated === true && state.data?.appState === "LOCKED"
      ? undefined
      : state?.data?.appState;
  });
  return lockDoubtOf(useLockedPage(), appState);
}
