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
    if (blocker.state !== "blocked") return undefined;
    // Another jump can end this one, also a link to the page that is open. The router throws at a late answer.
    let isOver = false;
    const forget = exit.ask(
      () => {
        if (!isOver) blocker.proceed();
      },
      () => {
        if (!isOver) blocker.reset();
      },
    );
    return () => {
      isOver = true;
      forget();
    };
  }, [blocker, exit]);
  return <PageExitContext value={exit}>{children}</PageExitContext>;
}
