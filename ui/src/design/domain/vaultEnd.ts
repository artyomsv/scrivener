import type { TextFunction } from "../../i18n/useText";

export interface VaultTimes {
  /** Until the nearer end. The minute that has started counts, so it is never 0 while the vault is open. */
  minutesLeft: number;
  /** UTC. The vault locks then if the user does nothing. It is never after the total end. */
  idleEnd: string;
  /** UTC. The vault locks then in any case. */
  totalEnd: string;
  /** UTC. No unlock gives a session that is open after it. Undefined: the service does not tell it. */
  loginEnd?: string | undefined;
}

/** L03: from here on the vault locks soon. */
const SOON_MINUTES = 2;

export function isSoon(times: VaultTimes | undefined): boolean {
  return times !== undefined && times.minutesLeft <= SOON_MINUTES;
}

/** The service writes no smaller gain (part 01, section 10.3). */
const SMALLEST_GAIN = 15_000;

/** False: the total time ends the vault. Then no action makes it longer, only an unlock. */
export function isIdleEnd({
  idleEnd,
  totalEnd,
}: Pick<VaultTimes, "idleEnd" | "totalEnd">): boolean {
  return Date.parse(totalEnd) - Date.parse(idleEnd) > SMALLEST_GAIN;
}

/** True: the login ends the session, so also a new unlock gives no more time. */
export function isLoginEnd({
  totalEnd,
  loginEnd,
}: Pick<VaultTimes, "totalEnd" | "loginEnd">): boolean {
  if (loginEnd === undefined) return false;
  return Date.parse(loginEnd) - Date.parse(totalEnd) <= SMALLEST_GAIN;
}

export function endText(text: TextFunction, times: VaultTimes): string {
  return text(isIdleEnd(times) ? "vault.locks_in" : "vault.ends_in", {
    minutes: times.minutesLeft,
  });
}
