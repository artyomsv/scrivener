import { useEffect, useLayoutEffect } from "react";
import { NavigationType, useNavigationType } from "react-router";

/** The place of each entry of the history. Only in memory, and only the key of the router and a number. */
const places = new Map<string, number>();

/** A low or narrow window scrolls the page, and a larger one scrolls only "main" (app/shell). The other is 0. */
function placeNow(): number {
  return window.scrollY + (document.querySelector("main")?.scrollTop ?? 0);
}

function goTo(place: number): void {
  window.scrollTo(0, place);
  const main = document.querySelector("main");
  if (main !== null) main.scrollTop = place;
}

/** True: the page has a field for its one task, for example the unlock page. */
function goToField(): boolean {
  const field = document.querySelector<HTMLElement>("main [data-page-start]");
  field?.focus({ preventScroll: true });
  return field !== null;
}

/**
 * At each change of the page the heading gets the focus, so a screen reader reads it, and the page starts
 * at the top. "Back" shows the old place (part 08, section 2.3). A field with "data-page-start" gets the
 * focus in place of the heading, also on the first page.
 */
export function usePageStart(entry: string, isFirst: boolean): void {
  const isBack = useNavigationType() === NavigationType.Pop;

  useLayoutEffect(() => {
    if (!isFirst) goTo(isBack ? (places.get(entry) ?? 0) : 0);
    function keep(): void {
      places.set(entry, placeNow());
    }
    // "scroll" of an element does not come up to the window, so this listens on the way down.
    const options = { passive: true, capture: true };
    window.addEventListener("scroll", keep, options);
    return () => {
      window.removeEventListener("scroll", keep, options);
    };
  }, [entry, isFirst, isBack]);

  useEffect(() => {
    if (goToField() || isFirst) return;
    const heading = document.querySelector<HTMLElement>("main h1");
    if (heading === null) return;
    heading.tabIndex = -1;
    heading.focus({ preventScroll: true });
  }, [entry, isFirst]);
}
