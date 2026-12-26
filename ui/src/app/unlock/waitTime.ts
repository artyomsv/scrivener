import { useEffect, useState } from "react";

const SECOND = 1000;
const MINUTE = 60 * SECOND;

/** The moment when a new try is possible, on two clocks. */
export interface WaitEnd {
  /** The clock of the device. A person can set it back. */
  date: number;
  /** Nobody can set this clock, but on some devices it stands still while they sleep. */
  steady: number;
}

export function endAfter(seconds: number): WaitEnd {
  const wait = seconds * SECOND;
  return { date: Date.now() + wait, steady: performance.now() + wait };
}

/** The clock that is further decides. Too early is harmless: the service refuses the try again. */
function timeLeft({ date, steady }: WaitEnd): number {
  return Math.min(date - Date.now(), steady - performance.now());
}

function minutesOf(end: WaitEnd): number {
  return Math.max(1, Math.ceil(timeLeft(end) / MINUTE));
}

export function useMinutesLeft(end: WaitEnd): number {
  const [minutes, setMinutes] = useState(() => minutesOf(end));
  useEffect(() => {
    const ticks = setInterval(() => {
      setMinutes(minutesOf(end));
    }, SECOND);
    return () => {
      clearInterval(ticks);
    };
  }, [end]);
  return minutes;
}

/** Says that the wait is over. Null: no wait runs. */
export function useWaitOver(end: WaitEnd | null, onOver: () => void): void {
  useEffect(() => {
    if (end === null) return undefined;
    const ticks = setInterval(() => {
      if (timeLeft(end) <= 0) onOver();
    }, SECOND);
    return () => {
      clearInterval(ticks);
    };
  }, [end, onOver]);
}
