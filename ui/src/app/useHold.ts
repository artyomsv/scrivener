import { useLockedPage } from "../session/lockedPage";
import type { UserState } from "./guard";

/** The state of the user as this page may show it: after a lock, an older "OPEN" counts as "LOCKED". */
export function useHold(): (user: UserState) => UserState {
  const { isLocked } = useLockedPage();
  return (user) =>
    isLocked && user.appState === "OPEN"
      ? { ...user, appState: "LOCKED" }
      : user;
}
