import { useQuery, useQueryClient } from "@tanstack/react-query";
import { type ReactElement, useEffect, useRef, useState } from "react";
import { isPollingHeld } from "../../api/changes";
import { usePageStateNumber } from "../../session/pageState";
import { dropNewLogin, readNewLogin } from "../../session/returnPath";
import { focusShownHeading } from "../settings/SettingsFrame";
import { meQuery } from "../startQueries";
import { useHold } from "../useHold";
import { accountQuery } from "./accountCalls";
import { ClosingAccount } from "./ClosingAccount";
import { type View, viewOf } from "./notices";
import { OwnAccount } from "./OwnAccount";
import { useNotice } from "./useNotice";

type Part = "none" | "own" | "closing";

function partOf(view: View | undefined): Part {
  if (view === undefined) return "none";
  return view === "own" ? "own" : "closing";
}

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
function usePartFocus(part: Part): void {
  const before = useRef<Part>("none");
  useEffect(() => {
    if (part === "none") return;
    const isOther = before.current !== "none" && before.current !== part;
    before.current = part;
    if (!isOther) return;
    if (part === "own") focusShownHeading();
    else document.querySelector<HTMLElement>("[data-closing] h2")?.focus();
  }, [part]);
}

/** P27. As long as the account is closing, all other pages lead here (part 08, section 2.3). */
export function AccountPage(): ReactElement {
  const { data: me } = useQuery({ ...meQuery, enabled: false });
  const hold = useHold();
  const {
    data: account,
    dataUpdatedAt,
    error,
    refetch,
  } = useQuery(accountQuery);
  const pageState = usePageStateNumber();
  const [firstState] = useState(pageState);
  const [newLogin, setNewLogin] = useState(readNewLogin);
  useEffect(() => {
    dropNewLogin();
  }, []);
  const isSame = useSameState(me?.appState, account?.state);

  let view: View | undefined;
  // The answer about the account wins: it says what the person can still do.
  if (account?.state === "CLOSING") view = viewOf(account);
  else if (account !== undefined && me !== undefined && isSame) view = "own";
  const part = partOf(view);
  usePartFocus(part);
  const [notice, onNotice] = useNotice(
    newLogin === "AWAY" ? { kind: "login_away" } : null,
    me,
    account,
    view,
    dataUpdatedAt,
  );
  // The new login has done its work. When the account comes back, the form must not open by itself.
  if (part === "closing" && newLogin !== null) setNewLogin(null);

  if (part === "closing") {
    return (
      <ClosingAccount
        deletion={account?.deletion}
        me={me}
        notice={notice}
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
      notice={notice}
      onNotice={onNotice}
    />
  );
}
