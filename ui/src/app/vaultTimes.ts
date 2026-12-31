import type { QueryClient } from "@tanstack/react-query";
import type { Me } from "../api/generated";
import { serverNow } from "../api/serverClock";
import { isIdleEnd } from "../design/domain/vaultEnd";
import { keepLockReason } from "../session/returnPath";
import { meQuery } from "./startQueries";

type Ends = Pick<Me, "idleEndsAt" | "totalEndsAt" | "loginEndsAt">;

export function userOf(client: QueryClient): Me | undefined {
  return client.getQueryData(meQuery.queryKey);
}

/** Milliseconds since 1970, by the clock of the server. Undefined without a session of the vault. */
export function endOf({ idleEndsAt, totalEndsAt }: Ends): number | undefined {
  const ends = [idleEndsAt, totalEndsAt].flatMap((end) =>
    end === undefined ? [] : [Date.parse(end)],
  );
  return ends.length === 0 ? undefined : Math.min(...ends);
}

/** The clock of the server comes in full seconds, so the one of this page can be a little late. */
const NEARLY_OVER = 2_000;

/**
 * Tells the unlock page that the idle time ended the vault, if it did. Call it before each lock that the
 * person did not ask for: a poll or another tab can say "LOCKED" in the second of the own end.
 *
 * @param user as the page knew it while the vault was open
 * @param nearly so many milliseconds before the end count as over
 */
export function keepEndReason(
  user: Ends | undefined,
  nearly = NEARLY_OVER,
): void {
  const end = user === undefined ? undefined : endOf(user);
  if (end === undefined || end - serverNow() > nearly) return;
  const { idleEndsAt: idleEnd, totalEndsAt: totalEnd } = user ?? {};
  if (idleEnd === undefined) return;
  if (totalEnd === undefined || isIdleEnd({ idleEnd, totalEnd })) {
    keepLockReason("IDLE");
  }
}

/**
 * Puts newer end times into the answer of GET /api/me. An answer that is old already, or that comes just
 * now, stays as it is: it must not look new again. A poll does not tell the end of the login, so the known
 * one stays.
 */
export function keepEnds(
  client: QueryClient,
  { idleEndsAt, totalEndsAt, loginEndsAt }: Ends,
): void {
  const state = client.getQueryState(meQuery.queryKey);
  if (state?.data === undefined || state.isInvalidated) return;
  if (state.fetchStatus !== "idle") return;
  const others = { ...state.data };
  delete others.idleEndsAt;
  delete others.totalEndsAt;
  delete others.loginEndsAt;
  client.setQueryData(
    meQuery.queryKey,
    {
      ...others,
      ...(idleEndsAt === undefined ? {} : { idleEndsAt }),
      ...(totalEndsAt === undefined ? {} : { totalEndsAt }),
      ...(loginEndsAt === undefined ? {} : { loginEndsAt }),
    },
    { updatedAt: state.dataUpdatedAt },
  );
}
