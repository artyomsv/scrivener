import { queryOptions } from "@tanstack/react-query";
import { ApiFault } from "../../api/apiError";
import { apiFetch } from "../../api/apiFetch";
import { callInTime } from "../../api/callLimit";
import type { ExportState, ExportView } from "../../api/generated";
import { keys, READS } from "../../api/queryKeys";
import { isStopped } from "../../design/forms/refusal";

const FIRST = { offset: 0, limit: 1 };

/** While a part runs, the other ones wait for its end. */
const RUNNING_MILLISECONDS = 5_000;
/** So the page hears of a list that ended before its time. */
const IDLE_MILLISECONDS = 60_000;

/** The app has gone to another page already (api/reactions.ts). */
const LEFT = [
  "login_required",
  "vault_locked",
  "vault_setup_incomplete",
  "account_closing",
];

export function codeOf(fault: unknown): string {
  return fault instanceof ApiFault ? fault.code : "";
}

/** Nobody has to read about it: a lock or the end of the login has stopped the call. */
export function isLeft(fault: unknown): boolean {
  return isStopped(fault) || LEFT.includes(codeOf(fault));
}

/** Only the number of the documents. */
export const documentCountQuery = queryOptions({
  queryKey: keys.documentList(FIRST),
  queryFn: ({ signal }) =>
    apiFetch("/api/documents/query", {
      method: "POST",
      json: FIRST,
      signal,
      userAction: false,
    }),
  select: ({ total }) => total,
});

/** For a vault without a document: true if it has no upload and no year either. */
export const restIsEmptyQuery = queryOptions({
  queryKey: [...READS["/api/periods"], "export"],
  queryFn: async ({ signal }): Promise<boolean> => {
    const options = { signal, userAction: false };
    const [uploads, years] = await Promise.all([
      apiFetch("/api/uploads", { ...options, query: FIRST }),
      apiFetch("/api/periods", options),
    ]);
    return uploads.total === 0 && years.items.length === 0;
  },
  // An upload gives no notice to the key of the years.
  staleTime: 0,
});

/** With a passed check, for one export. The service needs up to a minute for a large vault. */
export function startExport(checkId: string): Promise<ExportView> {
  return apiFetch("/api/exports", {
    method: "POST",
    json: {},
    checkId,
    userAction: true,
  });
}

/** Starts nothing. `not_found`: the list is over. */
export function exportStateQuery(exportId: string) {
  return queryOptions({
    queryKey: [...READS["/api/exports/{exportId}"], exportId],
    queryFn: ({ signal }) =>
      apiFetch("/api/exports/{exportId}", {
        ids: { exportId },
        signal,
        userAction: false,
      }),
    staleTime: 0,
    refetchOnWindowFocus: true,
    refetchInterval: ({ state }) =>
      state.data?.partRunning === true
        ? RUNNING_MILLISECONDS
        : IDLE_MILLISECONDS,
  });
}

/** The same question, for a press. It also says to the service that a person works here. */
export function askBeforePart(exportId: string): Promise<ExportState> {
  return callInTime("GET", (signal) =>
    apiFetch("/api/exports/{exportId}", {
      ids: { exportId },
      signal,
      userAction: true,
    }),
  );
}
