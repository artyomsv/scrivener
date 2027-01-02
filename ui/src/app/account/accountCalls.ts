import { type QueryClient, queryOptions } from "@tanstack/react-query";
import { ApiFault } from "../../api/apiError";
import { apiFetch } from "../../api/apiFetch";
import { callInTime } from "../../api/callLimit";
import type { AccountView } from "../../api/generated";
import { READS } from "../../api/queryKeys";
import { isStopped } from "../../design/forms/refusal";
import { meQuery } from "../startQueries";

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
 * @param checkId a passed check. With it, the deletion does not wait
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
      ...(checkId === undefined ? {} : { checkId }),
      signal,
      userAction: true,
    }),
  );
}

export function cancelDeletion(): Promise<AccountView> {
  return callInTime("DELETE", (signal) =>
    apiFetch("/api/account/deletion", {
      method: "DELETE",
      signal,
      userAction: true,
    }),
  );
}

/** An older answer that is still on its way must not come after it. */
export async function keepAccount(
  client: QueryClient,
  account: AccountView,
): Promise<void> {
  await client.cancelQueries({ queryKey: accountQuery.queryKey });
  client.setQueryData(accountQuery.queryKey, account);
}

/**
 * All tabs have one login. Another person can have logged in since this page was drawn, and then the press was
 * not for that account. Throws when nobody can say it.
 */
export async function isSameLogin(client: QueryClient): Promise<boolean> {
  const before = client.getQueryData(meQuery.queryKey)?.loginMark;
  const { loginMark } = await client.query({ ...meQuery, staleTime: 0 });
  return loginMark === before;
}

/** What the service knows now. Undefined: nobody could say it. */
export async function readAccount(
  client: QueryClient,
): Promise<AccountView | undefined> {
  try {
    const account = await callInTime("GET", (signal) =>
      apiFetch("/api/account", { signal, userAction: false }),
    );
    await keepAccount(client, account);
    return account;
  } catch {
    return undefined;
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
