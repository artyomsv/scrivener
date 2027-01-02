import { useQueryClient } from "@tanstack/react-query";
import { useCallback, useEffect, useState } from "react";
import { isPollingHeld } from "../../api/changes";
import type { AccountView, Me } from "../../api/generated";
import { loginMarkOf } from "./accountCalls";
import { endOf } from "./lostAnswer";
import { isShown, type Notice, noticeFor, type View } from "./notices";

/** What the page says, and of which login it is. */
interface Said {
  notice: Notice | null;
  loginMark: string | undefined;
}

/**
 * The notice of P27. It is about one login and one state of the account. With another one it goes for good, so no
 * person reads about the account of another person, and an old notice does not come back.
 *
 * @param view undefined: the page does not know the account yet
 * @param answer when the last answer about the account came
 */
export function useNotice(
  first: Notice | null,
  me: Me | undefined,
  account: AccountView | undefined,
  view: View | undefined,
  answer: number,
): [Notice | null, (notice: Notice | null) => void] {
  const client = useQueryClient();
  const [{ notice, loginMark }, setSaid] = useState<Said>({
    notice: first,
    loginMark: me?.loginMark,
  });
  const onNotice = useCallback(
    (next: Notice | null) => {
      setSaid({ notice: next, loginMark: loginMarkOf(client) });
    },
    [client],
  );

  const isOther =
    loginMark !== undefined &&
    me?.loginMark !== undefined &&
    me.loginMark !== loginMark;
  let left = notice;
  if (isOther) left = null;
  else if (view !== undefined) left = noticeFor(notice, view);
  if (left !== notice) onNotice(left);

  // The page looks by itself when a new answer comes, for example after a poll. Without an answer about the login
  // it cannot use it, so a new state of the login starts it once more.
  const appState = me?.appState;
  useEffect(() => {
    if (left?.kind !== "unknown" || account === undefined) return undefined;
    // The step that runs now reads the answer itself.
    if (answer === left.seen || isPollingHeld()) return undefined;
    let isOver = false;
    void endOf(client, left.sent, account).then((end) => {
      if (isOver || end === "UNKNOWN") return;
      onNotice(typeof end === "string" ? null : end);
    });
    return () => {
      isOver = true;
    };
  }, [client, left, account, answer, appState, onNotice]);

  const isVisible = left !== null && view !== undefined && isShown(left, view);
  return [isVisible ? left : null, onNotice];
}
