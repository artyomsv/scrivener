import type { ReactElement } from "react";
import { createMemoryRouter, RouterProvider } from "react-router";
import type { VaultTimes } from "../../design/domain/vaultEnd";
import { NotFoundPage } from "../NotFoundPage";
import { NOT_FOUND, PAGES } from "../pages";
import PrivacyPage from "../privacy/PrivacyPage";
import { AppFrame, type ShellFacts } from "../shell/AppFrame";
import { frameOf } from "../shell/frameOf";
import type { ShellNotice } from "../shell/shellNotice";
import * as parts from "../shell/shellParts";

// The shell takes the whole window, so each state has an own address, as the error screens have.

const NO_WORK = (): void => undefined;
const ACTIONS = {
  stayOpen: NO_WORK,
  unlockAgain: NO_WORK,
  lockNow: NO_WORK,
  lockEverywhere: NO_WORK,
};
const ROLES = ["corpus-editor", "operator"];

function timesWith(minutesLeft: number): VaultTimes {
  return {
    minutesLeft,
    idleEnd: new Date(1970, 0, 1, 14, 17).toISOString(),
    totalEnd: new Date(1970, 0, 1, 14, 46).toISOString(),
  };
}

const KEY_CHANGE: ShellNotice = {
  kind: "key_change",
  tone: "info",
  title: "TEST keys: 0 of 0 documents done.",
  help: "You can go on working.",
};

function sample(
  pageId: string,
  appState: string,
  more: Partial<ShellFacts> = {},
): ReactElement {
  const page = PAGES.find((each) => each.pageId === pageId) ?? NOT_FOUND;
  const shell: ShellFacts = {
    page,
    user: { appState, roles: ROLES },
    features: [],
    flags: {},
    actions: ACTIONS,
    ...more,
  };
  return (
    <AppFrame kind={frameOf(page, appState)} shell={shell} parts={parts}>
      <NotFoundPage />
    </AppFrame>
  );
}

/** The page asks the router for the way back. */
const PRIVACY = createMemoryRouter([
  {
    path: "*",
    element: (
      <AppFrame kind="public">
        <title>TEST privacy page</title>
        <PrivacyPage />
      </AppFrame>
    ),
  },
]);

const SHELLS: ReadonlyMap<string, () => ReactElement> = new Map([
  [
    "#shell-open",
    () =>
      sample("P32", "OPEN", {
        times: timesWith(12),
        notes: { documents: "14 to check", questions: "3 open" },
      }),
  ],
  [
    "#shell-soon",
    () => sample("P22", "OPEN", { times: timesWith(1), notices: [KEY_CHANGE] }),
  ],
  ["#shell-locked", () => sample("P21", "LOCKED")],
  ["#privacy", () => <RouterProvider router={PRIVACY} />],
  ["#shell-setup", () => sample("P22", "NO_VAULT")],
]);

/** Undefined: the address names no sample of this file. */
export function shellSample(hash: string): ReactElement | undefined {
  return SHELLS.get(hash)?.();
}
