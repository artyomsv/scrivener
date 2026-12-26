import { type RefObject, useEffect, useRef } from "react";
import { useAnnouncer } from "../../design/primitives/LiveRegions";
import { useText } from "../../i18n/useText";

interface WaitPlace {
  /** What the page shows now. A wait that ends in another part is no news. */
  part: string;
  isWaiting: boolean;
  heading: RefObject<HTMLElement | null>;
  /** The form is somewhere in it. */
  place: RefObject<HTMLElement | null>;
}

/** After too many tries, the field goes away and comes back, and the focus must not get lost. */
export function useWaitFocus({
  part,
  isWaiting,
  heading,
  place,
}: WaitPlace): void {
  const { announce } = useAnnouncer();
  const waitOver = useText()("unlock.again_now");
  /** The part that waits for a new try. */
  const waiting = useRef<string>(null);
  useEffect(() => {
    const before = waiting.current;
    waiting.current = isWaiting ? part : null;
    if (isWaiting) {
      if (before !== part) heading.current?.focus();
      return;
    }
    if (before !== part) return;
    announce(waitOver);
    // The focus was on a button that is gone.
    if (document.activeElement !== document.body) return;
    place.current
      ?.querySelector<HTMLInputElement>("form input:not([readonly])")
      ?.focus();
  }, [isWaiting, part, announce, waitOver, heading, place]);
}
