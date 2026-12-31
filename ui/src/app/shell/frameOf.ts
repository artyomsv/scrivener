import type { Page } from "../pages";

/**
 * What stands around a page (part 08, section 6.2):
 * "start": only the name of the app. The app does not know yet where the user goes, and a button that goes
 * away during a press does nothing.
 * "welcome": only the name of the app. The page has its own way in and its own footer.
 * "public": the name, the privacy page and the language. Also for each error screen X1 to X6.
 * "locked": the navigation with only the links that work without an open vault.
 * "open": the whole navigation.
 */
export type FrameKind = "start" | "welcome" | "public" | "locked" | "open";

/** The set-up is a way with one next step, and the privacy page is for everybody. */
const WITHOUT_NAVIGATION = ["P02", "P31"];
const WITHOUT_OPEN_VAULT = ["NO_VAULT", "SETUP", "LOCKED", "CLOSING"];

/**
 * The state is undefined as long as nobody knows the user. An unknown state gets no navigation.
 * isWaiting: the page can still go to another one. False: a start screen or "Page not found" stays.
 */
export function frameOf(
  { pageId, needs }: Pick<Page, "pageId" | "needs">,
  appState: string | undefined,
  isWaiting = true,
): FrameKind {
  if (pageId === "P01") return "welcome";
  // An anonymous user goes to P01 from each page that is not for everybody.
  const hasNoPlace = appState === undefined || appState === "ANONYMOUS";
  if (needs !== "A" && hasNoPlace && isWaiting) return "start";
  if (WITHOUT_NAVIGATION.includes(pageId)) return "public";
  if (appState === "OPEN") return "open";
  return WITHOUT_OPEN_VAULT.includes(appState ?? "") ? "locked" : "public";
}
