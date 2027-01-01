import { useMemo, useSyncExternalStore } from "react";
import type { Me } from "../../api/generated";
import { serverNow } from "../../api/serverClock";
import type { VaultTimes } from "../../design/domain/vaultEnd";
import { endOf } from "../vaultTimes";

const MINUTE = 60_000;

/** The clock of the server comes in full seconds, so it can step back a little with an answer. */
const STEP_BACK = 2_000;

/** A timer stands still while the device sleeps, and an answer can correct the clock. */
const LONGEST_WAIT = 1_000;

interface MinuteClock {
  now: () => number | undefined;
  watch: (tell: () => void) => () => void;
}

/** Counts the minutes until one end. Undefined after it: then nobody knows that the vault is open. */
function minutesUntil(end: number | undefined): MinuteClock {
  let shown: number | undefined;

  function now(): number | undefined {
    const left = end === undefined ? 0 : end - serverNow();
    if (left <= 0) return undefined;
    const minutes = Math.ceil(left / MINUTE);
    // A small step back must not close the warning and open it again. After a longer one, the clock was wrong
    // before and is right now.
    if (
      shown === undefined ||
      minutes < shown ||
      left > shown * MINUTE + STEP_BACK
    ) {
      shown = minutes;
    }
    return shown;
  }

  function watch(tell: () => void): () => void {
    if (end === undefined) return () => undefined;
    const last = end;
    let timer: ReturnType<typeof setTimeout> | undefined;
    function look(): void {
      clearTimeout(timer);
      tell();
      const next = (last - serverNow()) % MINUTE;
      timer = setTimeout(
        look,
        next > 0 ? Math.min(next, LONGEST_WAIT) : LONGEST_WAIT,
      );
    }
    // A tab that was hidden.
    document.addEventListener("visibilitychange", look);
    look();
    return () => {
      clearTimeout(timer);
      document.removeEventListener("visibilitychange", look);
    };
  }

  return { now, watch };
}

/** Undefined without an open vault and after its end. It changes once a minute, and with each new end. */
export function useVaultTimes(user: Me | undefined): VaultTimes | undefined {
  const {
    idleEndsAt: idleEnd,
    totalEndsAt: totalEnd,
    loginEndsAt: loginEnd,
  } = user ?? {};
  const end = user === undefined ? undefined : endOf(user);
  const clock = useMemo(() => minutesUntil(end), [end]);
  const minutesLeft = useSyncExternalStore(clock.watch, clock.now);
  if (minutesLeft === undefined) return undefined;
  if (idleEnd === undefined || totalEnd === undefined) return undefined;
  return { minutesLeft, idleEnd, totalEnd, loginEnd };
}
