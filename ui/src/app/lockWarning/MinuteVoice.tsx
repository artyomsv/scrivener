import { useEffect, useState } from "react";
import { useAnnouncer } from "../../design/primitives/LiveRegions";

/**
 * A screen reader reads the dialog when it opens. After that it hears the time only once more: at the last
 * minute (part 08, section 14.1).
 */
export function MinuteVoice({
  minutes,
  words,
}: {
  minutes: number;
  words: string;
}): null {
  const { announce } = useAnnouncer();
  const [first] = useState(minutes);
  const isLast = minutes === -1 && first !== 1;
  useEffect(() => {
    if (isLast) announce(words, "assertive");
  }, [announce, isLast, words]);
  return null;
}
