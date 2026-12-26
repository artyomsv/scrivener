import { useMemo, useSyncExternalStore } from "react";
import type { Me } from "../../api/generated";
import { serverNow } from "../../api/serverClock";
import type { VaultTimes } from "../../design/domain/vaultEnd";
import { endOf } from "../vaultTimes";

const MINUTE = 60_000;

interface MinuteClock {
  now: () => number | undefined;
  watch: (tell: () => void) => () => void;
}

/** Counts the minutes until one end. */
function minutesUntil(end: number | undefined): MinuteClock {
  // The clock of the server comes in full seconds, so it can step back a little with an answer. Without
  // this, the warning could go away and come again.
  let least = Infinity;

  function now(): number | undefined {
    if (end === undefined) return undefined;
    const minutes = Math.ceil((end - serverNow()) / MINUTE);
    least = Math.max(0, Math.min(least, minutes));
    return least;
  }

  function watch(tell: () => void): () => void {
    if (end === undefined) return () => undefined;
    let timer: ReturnType<typeof setTimeout> | undefined;
    const last = end;
    function look(): void {
      clearTimeout(timer);
      tell();
      const left = last - serverNow();
      if (left <= 0) return;
      const next = left % MINUTE;
      timer = setTimeout(look, next === 0 ? MINUTE : next);
    }
    // A timer stands still while the device sleeps.
    document.addEventListener("visibilitychange", look);
    look();
    return () => {
      clearTimeout(timer);
      document.removeEventListener("visibilitychange", look);
    };
  }

  return { now, watch };
}

/** Undefined without an open vault. It changes once a minute, and with each new end. */
export function useVaultTimes(user: Me | undefined): VaultTimes | undefined {
  const { idleEndsAt: idleEnd, totalEndsAt: totalEnd } = user ?? {};
  const end = user === undefined ? undefined : endOf(user);
  const clock = useMemo(() => minutesUntil(end), [end]);
  const minutesLeft = useSyncExternalStore(clock.watch, clock.now);
  if (minutesLeft === undefined) return undefined;
  if (idleEnd === undefined || totalEnd === undefined) return undefined;
  return { minutesLeft, idleEnd, totalEnd };
}
