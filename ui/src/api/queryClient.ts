import { hashKey, QueryClient } from "@tanstack/react-query";
import { ApiFault } from "./apiError";
import { clearOpenedData, runEach } from "./openedData";
import { keys, READS } from "./queryKeys";

const RETRIES = 2;

/** Only a GET, and only without a connection or with 503 (part 08, section 3.2). */
export function shouldRetry(failures: number, error: Error): boolean {
  return (
    failures < RETRIES &&
    error instanceof ApiFault &&
    error.method === "GET" &&
    (error.status === 0 || error.status === 503)
  );
}

/** The pause that the server named, else 1 and 2 seconds. */
export function retryPause(failures: number, error: Error): number {
  const named = error instanceof ApiFault ? error.retryAfterSeconds : undefined;
  return 1000 * (named ?? 2 ** failures);
}

export function makeQueryClient(): QueryClient {
  return new QueryClient({
    defaultOptions: {
      queries: {
        staleTime: 30_000,
        gcTime: 5 * 60_000,
        // Polling marks old data as old.
        refetchOnWindowFocus: false,
        // Else a query waits in silence while the browser says that it is offline.
        networkMode: "always",
        retry: shouldRetry,
        retryDelay: retryPause,
      },
      // A change is never repeated by itself.
      mutations: { retry: false, networkMode: "always" },
    },
  });
}

/** The first one says which login it is, and the second one is the same for everybody. */
const OF_NO_PERSON = [READS["/api/me"], READS["/api/public-config"]].map(
  (key) => hashKey(key),
);

/** Another person has logged in: drops what the service said about the one before without an open vault. */
export function forgetPerson(client: QueryClient): void {
  const queries = client.getQueryCache().findAll({
    queryKey: ["login"],
    predicate: ({ queryHash }) => !OF_NO_PERSON.includes(queryHash),
  });
  runEach(
    queries.map((query) => () => {
      query.reset();
    }),
  );
}

/** Drops the data of the open vault at a lock (part 08, section 4). */
export function forgetOpened(client: QueryClient): void {
  const queries = client.getQueryCache().findAll({ queryKey: keys.open });
  runEach([
    // A page that stays keeps the last data that it got, also after removeQueries. The reset takes it away.
    ...queries.map((query) => () => {
      query.reset();
    }),
    () => {
      client.removeQueries({ queryKey: keys.open });
    },
    () => {
      client.getMutationCache().clear();
    },
    clearOpenedData,
  ]);
}
