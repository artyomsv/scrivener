import { useCallback, useEffect, useState } from "react";

const FIRST_PAUSE = 5;
const LONGEST_PAUSE = 60;

export interface NextTry {
  /** Null: a try runs now. */
  seconds: number | null;
  tryNow: () => void;
}

/** 5, 10, 20, 40 and then 60 seconds, but never less than the server named. */
function pauseAfter(tries: number, named: number): number {
  return Math.max(named, Math.min(FIRST_PAUSE * 2 ** tries, LONGEST_PAUSE));
}

/** Counts down to the next try. The promise of "onTry" ends with the try, also with one that failed. */
export function useNextTry(
  onTry: () => Promise<void>,
  retryAfterSeconds = 0,
): NextTry {
  const [tries, setTries] = useState(0);
  const [waited, setWaited] = useState(0);
  const [isRunning, setRunning] = useState(false);
  const left = Math.max(pauseAfter(tries, retryAfterSeconds) - waited, 1);

  const tryNow = useCallback(() => {
    function end(): void {
      setTries((count) => count + 1);
      setWaited(0);
      setRunning(false);
    }
    setRunning(true);
    onTry().then(end, end);
  }, [onTry]);

  useEffect(() => {
    if (isRunning) return undefined;
    const timer = setTimeout(() => {
      if (left === 1) tryNow();
      else setWaited((seconds) => seconds + 1);
    }, 1000);
    return () => {
      clearTimeout(timer);
    };
  }, [isRunning, left, tryNow]);

  return { seconds: isRunning ? null : left, tryNow };
}
