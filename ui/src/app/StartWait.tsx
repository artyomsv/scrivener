import { type ReactElement, useEffect, useState } from "react";
import { LOADING_AFTER_MS } from "../design/primitives/LiveRegions";
import { Skeleton } from "../design/primitives/Skeleton";
import { useText } from "../i18n/useText";

const SHOWN_AFTER_MS = 1000;
const LONG_AFTER_MS = 10_000;

function useHasWaited(milliseconds: number): boolean {
  const [hasWaited, setHasWaited] = useState(false);
  useEffect(() => {
    const timer = setTimeout(() => {
      setHasWaited(true);
    }, milliseconds);
    return () => {
      clearTimeout(timer);
    };
  }, [milliseconds]);
  return hasWaited;
}

/** Stands in the place of the whole page until its first answer is there (part 08, section 6.3, "Start"). */
export function StartWait(): ReactElement | null {
  const text = useText();
  // The skeleton itself waits for the rest.
  const isShown = useHasWaited(SHOWN_AFTER_MS - LOADING_AFTER_MS);
  const isLong = useHasWaited(LONG_AFTER_MS);
  if (!isShown) return null;
  return (
    <>
      <title>{`${text("notice.loading")} - ${text("app.name")}`}</title>
      <Skeleton title={text("screen.page_loading")}>
        {isLong ? text("screen.page_loading_long") : undefined}
      </Skeleton>
    </>
  );
}
