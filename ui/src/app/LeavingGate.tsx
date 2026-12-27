import { type ReactElement, type ReactNode, useEffect, useState } from "react";
import { NavigationType, useBlocker } from "react-router";
import { makePageExit, PageExitContext } from "../design/forms/pageExit";

/**
 * Stops the way to another page while a form has unsaved input (part 08, section 16, rule 7). The app
 * itself jumps with "replace", for example after a lock or at the end of a login. This is never stopped.
 */
export function LeavingGate({
  children,
}: {
  children: ReactNode;
}): ReactElement {
  const [exit] = useState(makePageExit);
  const blocker = useBlocker(
    ({ currentLocation, nextLocation, historyAction }) =>
      historyAction !== NavigationType.Replace &&
      currentLocation.pathname !== nextLocation.pathname &&
      exit.isHeld(),
  );
  useEffect(() => {
    if (blocker.state !== "blocked") return;
    exit.ask(
      () => {
        blocker.proceed();
      },
      () => {
        blocker.reset();
      },
    );
  }, [blocker, exit]);
  return <PageExitContext value={exit}>{children}</PageExitContext>;
}
