import type { QueryClient } from "@tanstack/react-query";
import type { AccountView } from "../../api/generated";
import { dropDeletionEnd, keepDeletionEnd } from "../../session/returnPath";
import { tellTabs } from "../../session/tabMessages";
import {
  accountQuery,
  isSameLogin,
  keepAccount,
  loginMarkOf,
  readAccount,
} from "./accountCalls";
import type { Notice } from "./notices";

// What was sent, and what is known about it. The first question after a lost answer, "Look again" and a poll all
// use this one rule.

/** A request that went out. */
export interface Sent {
  step: "DELETION" | "CANCEL";
  /** Of the login that sent it. */
  loginMark: string | undefined;
}

export function sentNow(client: QueryClient, step: Sent["step"]): Sent {
  return { step, loginMark: loginMarkOf(client) };
}

/** No answer says how the request ended. The next answer about the account can say it. */
export function unknownEnd(client: QueryClient, sent: Sent): Notice {
  const seen = client.getQueryState(accountQuery.queryKey)?.dataUpdatedAt;
  return { kind: "unknown", sent, seen: seen ?? 0 };
}

/**
 * "CLOSING": the deletion is there. "PLANNED": the cancel did nothing. "OTHER_LOGIN": the account is the one of
 * another login, so it says nothing about this request. "UNKNOWN": nobody can say whose account it is.
 */
export type End = Notice | "CLOSING" | "PLANNED" | "OTHER_LOGIN" | "UNKNOWN";

/**
 * How the request ended, by an answer that came after it. It also keeps or drops the note for the welcome page.
 *
 * @param account as the service has just given it
 */
export async function endOf(
  client: QueryClient,
  sent: Sent,
  account: AccountView,
): Promise<End> {
  try {
    if (!(await isSameLogin(client, sent.loginMark))) return "OTHER_LOGIN";
  } catch {
    return "UNKNOWN";
  }
  const isClosing = account.state === "CLOSING";
  if (sent.step === "DELETION") {
    // A late request can still start it, so the note stays for some time (session/returnPath.ts).
    return isClosing ? "CLOSING" : { kind: "still_there", sent };
  }
  if (!isClosing) {
    dropDeletionEnd();
    // The other tabs stand on this page too. They ask the service again, and it says where they can go.
    tellTabs("locked");
    return { kind: "cancelled" };
  }
  if (account.deletion?.state === "PLANNED") {
    dropDeletionEnd();
    return "PLANNED";
  }
  keepDeletionEnd("RUNS", sent.loginMark);
  return { kind: "too_late" };
}

export interface Known {
  end: End;
  /** Undefined: no answer came. */
  account: AccountView | undefined;
}

/**
 * Asks the service how the request ended. The page gets the answer only when it is known whose account it is, so
 * without that it stays as it was, with "Look again". Null: the login has ended, and the app goes to the welcome
 * page.
 */
export async function askEnd(
  client: QueryClient,
  sent: Sent,
): Promise<Known | null> {
  const account = await readAccount();
  if (account === null) return null;
  if (account === undefined) return { end: "UNKNOWN", account };
  const end = await endOf(client, sent, account);
  if (end === "UNKNOWN" || end === "OTHER_LOGIN") return { end, account };
  const isKept = await keepAccount(client, account, sent.loginMark);
  return { end: isKept ? end : "OTHER_LOGIN", account };
}
