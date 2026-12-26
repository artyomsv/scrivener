import type { ReactNode } from "react";
import { useLockedPage } from "../session/lockedPage";

/** Shows nothing while the browser keeps this page for its button "Back". */
export function AwayGate({ children }: { children: ReactNode }): ReactNode {
  return useLockedPage().isAway === true ? null : children;
}
