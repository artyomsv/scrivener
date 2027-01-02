import { useQuery, useQueryClient } from "@tanstack/react-query";
import { type ReactElement, useEffect, useRef, useState } from "react";
import { isPollingHeld } from "../../api/changes";
import { usePageStateNumber } from "../../session/pageState";
import {
  dropDeletionEnd,
  dropNewLogin,
  readNewLogin,
} from "../../session/returnPath";
import { focusShownHeading } from "../settings/SettingsFrame";
import { meQuery } from "../startQueries";
import { useHold } from "../useHold";
import { accountQuery } from "./accountCalls";
import { ClosingAccount } from "./ClosingAccount";
import { type Notice, noticeFor } from "./notices";
import { OwnAccount } from "./OwnAccount";

type View = "none" | "own" | "closing";

/** One answer can be older than the other one. Each new pair asks for both again, and only once. */
function useSameState(appState?: string, accountState?: string): boolean {
  const client = useQueryClient();
  const isSame = (appState === "CLOSING") === (accountState === "CLOSING");
  useEffect(() => {
    if (isSame || appState === undefined || accountState === undefined) return;
    // The page itself changes the state now, or it logs out. It asks when this is over.
    if (isPollingHeld()) return;
    void client.invalidateQueries({ queryKey: meQuery.queryKey });
    void client.invalidateQueries({ queryKey: accountQuery.queryKey });
  }, [client, isSame, appState, accountState]);
  return isSame;
}

/** When the other view comes in the place of the one that the person used, the focus must not get lost. */
function useViewFocus(view: View): void {
  const before = useRef<View>("none");
  useEffect(() => {
    if (view === "none") return;
    const isOther = before.current !== "none" && before.current !== view;
    before.current = view;
    if (!isOther) return;
    if (view === "own") focusShownHeading();
    else document.querySelector<HTMLElement>("[data-closing] h2")?.focus();
  }, [view]);
}

/** P27. As long as the account is closing, all other pages lead here (part 08, section 2.3). */
export function AccountPage(): ReactElement {
  const { data: me } = useQuery({ ...meQuery, enabled: false });
  const hold = useHold();
  const { data: account, error, refetch } = useQuery(accountQuery);
  const pageState = usePageStateNumber();
  const [firstState] = useState(pageState);
  const [newLogin, setNewLogin] = useState(readNewLogin);
  useEffect(() => {
    dropNewLogin();
  }, []);
  const [notice, onNotice] = useState<Notice | null>(
    newLogin === "AWAY" ? { kind: "login_away" } : null,
  );
  const isSame = useSameState(me?.appState, account?.state);

  let view: View = "none";
  // The answer about the account wins: it says what the person can still do.
  if (account?.state === "CLOSING") view = "closing";
  else if (account !== undefined && me !== undefined && isSame) view = "own";
  useViewFocus(view);
  // The new login has done its work. When the account comes back, the form must not open by itself.
  if (view === "closing" && newLogin !== null) setNewLogin(null);
  const shown = view === "none" ? null : noticeFor(notice, view === "closing");
  // For good: an old notice must not come back when the account changes once more.
  if (view !== "none" && shown !== notice) onNotice(shown);
  useEffect(() => {
    // The account is active again, so a cancel without an answer has its end.
    if (notice?.kind === "cancelled") dropDeletionEnd();
  }, [notice]);

  if (view === "closing") {
    return (
      <ClosingAccount
        deletion={account?.deletion}
        notice={shown}
        onNotice={onNotice}
      />
    );
  }
  return (
    <OwnAccount
      // After a lock or another login, the form begins again.
      key={pageState}
      appState={me === undefined ? "" : hold(me).appState}
      missing={
        view === "own"
          ? null
          : {
              error: account === undefined ? error : null,
              onTryAgain: () => void refetch(),
            }
      }
      // Only once: after a lock or another login, nobody has just logged in here.
      newLogin={pageState === firstState ? newLogin : null}
      notice={shown}
      onNotice={onNotice}
    />
  );
}
