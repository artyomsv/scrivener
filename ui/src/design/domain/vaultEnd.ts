import type { TextFunction } from "../../i18n/useText";

export interface VaultTimes {
  /** Until the nearer end. The minute that has started counts, so it is never 0 while the vault is open. */
  minutesLeft: number;
  /** UTC. The vault locks then if the user does nothing. */
  idleEnd: string;
  /** UTC. The vault locks then in any case. */
  totalEnd: string;
}

/** L03: from here on the vault locks soon. */
const SOON_MINUTES = 2;

export function isSoon(times: VaultTimes | undefined): boolean {
  return times !== undefined && times.minutesLeft <= SOON_MINUTES;
}

/** False: the total time ends first, or at the same time. Then no action makes it longer, only an unlock. */
export function isIdleEnd({ idleEnd, totalEnd }: VaultTimes): boolean {
  return Date.parse(idleEnd) < Date.parse(totalEnd);
}

export function endText(text: TextFunction, times: VaultTimes): string {
  return text(isIdleEnd(times) ? "vault.locks_in" : "vault.ends_in", {
    minutes: times.minutesLeft,
  });
}
