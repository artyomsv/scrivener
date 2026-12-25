import { useEffect, useLayoutEffect } from "react";
import { NavigationType, useNavigationType } from "react-router";

/** The place of each entry of the history. Only in memory, and only the key of the router and a number. */
const places = new Map<string, number>();

/**
 * At each change of the page the heading gets the focus, so a screen reader reads it, and the page starts
 * at the top. "Back" shows the old place (part 08, section 2.3).
 */
export function usePageStart(entry: string, isFirst: boolean): void {
  const isBack = useNavigationType() === NavigationType.Pop;

  useLayoutEffect(() => {
    if (!isFirst) window.scrollTo(0, isBack ? (places.get(entry) ?? 0) : 0);
    function keep(): void {
      places.set(entry, window.scrollY);
    }
    window.addEventListener("scroll", keep, { passive: true });
    return () => {
      window.removeEventListener("scroll", keep);
    };
  }, [entry, isFirst, isBack]);

  useEffect(() => {
    if (isFirst) return;
    const heading = document.querySelector<HTMLElement>("main h1");
    if (heading === null) return;
    heading.tabIndex = -1;
    heading.focus({ preventScroll: true });
  }, [entry, isFirst]);
}
