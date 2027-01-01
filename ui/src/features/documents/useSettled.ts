import { useEffect, useState } from "react";
import { useIsBelowWarning } from "../../design/primitives/onlyDialog";

/**
 * Longer than the time between the two presses of a double click or a double tap, and than a press needs
 * that was already on its way when the question came (part 08, section 14.6).
 */
export const SECOND_PRESS_MILLISECONDS = 700;

/**
 * False for a short time after each new value of `shown`. A person has not read it yet. The same is true
 * after the lock warning: its "Stay open" can stand above the button that waits here.
 */
export function useSettled(shown: object): boolean {
  const [settled, setSettled] = useState<object | null>(null);
  const isBelow = useIsBelowWarning();
  useEffect(() => {
    if (isBelow) return undefined;
    const timer = setTimeout(() => {
      setSettled(shown);
    }, SECOND_PRESS_MILLISECONDS);
    return () => {
      clearTimeout(timer);
      setSettled(null);
    };
  }, [shown, isBelow]);
  return settled === shown;
}
