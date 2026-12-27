import { type QueryClient, queryOptions } from "@tanstack/react-query";
import { apiFetch } from "../../api/apiFetch";
import type { MethodView } from "../../api/generated";
import { keys } from "../../api/queryKeys";
import { withTimeLimit } from "../../api/timeLimit";
import { meQuery } from "../startQueries";

export interface KeyList {
  methods: readonly MethodView[];
  /** The vault was open for this answer. Else no name and no number is in it. */
  isOpen: boolean;
}

/** An open and a locked vault have their own entries, so no name of the open one stays. */
export function keysQuery(isOpen: boolean) {
  return queryOptions({
    queryKey: keys.unlockMethods(isOpen),
    queryFn: async ({ client, signal }): Promise<KeyList> => {
      const { methods } = await apiFetch("/api/vault", {
        signal,
        userAction: false,
      });
      // The vault can have locked itself. Then a missing number does not mean 1.
      const { appState } = await client.query({ ...meQuery, staleTime: 0 });
      return { methods, isOpen: appState === "OPEN" };
    },
    // Another tab can have given a new name.
    staleTime: 0,
    refetchOnWindowFocus: true,
  });
}

/** A lock stops the call, so a late answer never comes to the list. */
export async function renameKey(
  client: QueryClient,
  methodId: string,
  label: string,
): Promise<void> {
  const renamed = await withTimeLimit("PATCH", (signal) =>
    apiFetch("/api/vault/methods/{methodId}", {
      method: "PATCH",
      ids: { methodId },
      json: { label },
      signal,
      userAction: true,
    }),
  );
  const { queryKey } = keysQuery(true);
  // A read that began before the save would bring the old name back.
  await client.cancelQueries({ queryKey });
  const isOld = client.getQueryState(queryKey)?.status === "error";
  client.setQueryData(queryKey, (old) =>
    old === undefined
      ? undefined
      : {
          ...old,
          methods: old.methods.map((each) =>
            each.id === renamed.id ? renamed : each,
          ),
        },
  );
  // The new name takes the error away, but the rest of the list is still old.
  if (isOld) void client.invalidateQueries({ queryKey });
}
