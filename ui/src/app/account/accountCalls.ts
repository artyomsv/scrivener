import { type QueryClient, queryOptions } from "@tanstack/react-query";
import { ApiFault } from "../../api/apiError";
import { apiFetch } from "../../api/apiFetch";
import { callInTime } from "../../api/callLimit";
import type { AccountView } from "../../api/generated";
import { READS } from "../../api/queryKeys";
import { isStopped } from "../../design/forms/refusal";
import { meQuery } from "../startQueries";

export const LOGIN_REQUIRED = "login_required";

/** A notice of a change names a vault, and a person without one hears nothing when the deletion starts. */
const CLOSING_MILLISECONDS = 60_000;

export const accountQuery = queryOptions({
  queryKey: READS["/api/account"],
  queryFn: ({ signal }) =>
    apiFetch("/api/account", { signal, userAction: false }),
  // Another tab or another device can have asked for the deletion, or cancelled it.
  staleTime: 0,
  refetchOnWindowFocus: true,
  refetchInterval: ({ state }) =>
    state.data?.state === "CLOSING" ? CLOSING_MILLISECONDS : false,
});

/**
 * The service keeps the key with the deletion. So the same request never makes two of them, also when it
 * comes late or a second time.
 *
 * @param checkId a passed check. With it, the deletion does not wait, and the call must run in withOpenEnd
 */
export function askForDeletion(
  idempotencyKey: string,
  checkId?: string,
): Promise<AccountView> {
  return callInTime("POST", (signal) =>
    apiFetch("/api/account/deletion", {
      method: "POST",
      json: {},
      idempotencyKey,
      ...(checkId === undefined ? {} : { checkId, ownCode: LOGIN_REQUIRED }),
      signal,
      userAction: true,
    }),
  );
}

/** It must run in withOpenEnd. */
export function cancelDeletion(): Promise<AccountView> {
  return callInTime("DELETE", (signal) =>
    apiFetch("/api/account/deletion", {
      method: "DELETE",
      ownCode: LOGIN_REQUIRED,
      signal,
      userAction: true,
    }),
  );
}

/** Of the login that this page knows. */
export function loginMarkOf(client: QueryClient): string | undefined {
  return client.getQueryData(meQuery.queryKey)?.loginMark;
}

/**
 * An older answer that is still on its way must not come after it.
 *
 * @param loginMark of the login whose account it is
 * @returns false: this page knows of another login since then, which must not see it
 */
export async function keepAccount(
  client: QueryClient,
  account: AccountView,
  loginMark: string | undefined,
): Promise<boolean> {
  if (loginMarkOf(client) !== loginMark) return false;
  await client.cancelQueries({ queryKey: accountQuery.queryKey });
  // The wait is short, but the answer about the login can come in it.
  if (loginMarkOf(client) !== loginMark) return false;
  client.setQueryData(accountQuery.queryKey, account);
  return true;
}

/**
 * All tabs have one login. Another person can have logged in since then, and then the press was not for that
 * account. Throws when nobody can say it, also when the login has ended.
 */
export async function isSameLogin(
  client: QueryClient,
  before: string | undefined,
): Promise<boolean> {
  const { loginMark } = await client.query({ ...meQuery, staleTime: 0 });
  return loginMark === before;
}

/**
 * What the service knows now. Undefined: nobody could say it. Null: the login has ended, and the app goes to the
 * welcome page.
 */
export async function readAccount(): Promise<AccountView | null | undefined> {
  try {
    return await callInTime("GET", (signal) =>
      apiFetch("/api/account", { signal, userAction: false }),
    );
  } catch (fault) {
    return codeOf(fault) === LOGIN_REQUIRED ? null : undefined;
  }
}

export function codeOf(fault: unknown): string {
  return fault instanceof ApiFault ? fault.code : "";
}

/** The service can have done what the call asked for: no answer came, or none that says "no". */
export function isLost(fault: unknown): boolean {
  if (isStopped(fault)) return true;
  return (
    fault instanceof ApiFault && (fault.status === 0 || fault.status >= 500)
  );
}
