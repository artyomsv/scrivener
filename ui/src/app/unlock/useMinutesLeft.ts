import { useEffect, useState } from "react";

export const SECOND = 1000;
const MINUTE = 60 * SECOND;

/** Counts the minutes down to a moment, and then says once that the time is over. */
export function useMinutesLeft(end: number, onOver: () => void): number {
  const [now, setNow] = useState(() => Date.now());
  const isOver = now >= end;

  useEffect(() => {
    // A device that slept has missed the ticks, but not the time.
    const ticks = setInterval(() => {
      setNow(Date.now());
    }, SECOND);
    return () => {
      clearInterval(ticks);
    };
  }, []);
  useEffect(() => {
    if (isOver) onOver();
  }, [isOver, onOver]);

  return Math.max(1, Math.ceil((end - now) / MINUTE));
}
