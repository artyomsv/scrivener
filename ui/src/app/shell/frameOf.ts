import type { Page } from "../pages";

/**
 * What stands around a page (part 08, section 6.2):
 * "welcome": only the name of the app. The page has its own way in and its own footer.
 * "public": the name, the privacy page and the language. Also for each error screen X1 to X6.
 * "locked": the navigation with only the links that work without an open vault.
 * "open": the whole navigation.
 */
export type FrameKind = "welcome" | "public" | "locked" | "open";

/** The set-up is a way with one next step, and the privacy page is for everybody. */
const WITHOUT_NAVIGATION = ["P02", "P31"];
const WITHOUT_OPEN_VAULT = ["NO_VAULT", "SETUP", "LOCKED", "CLOSING"];

/** The state is undefined as long as nobody knows the user. An unknown state gets no navigation. */
export function frameOf(
  { pageId }: Pick<Page, "pageId">,
  appState: string | undefined,
): FrameKind {
  if (pageId === "P01") return "welcome";
  if (WITHOUT_NAVIGATION.includes(pageId)) return "public";
  if (appState === "OPEN") return "open";
  return WITHOUT_OPEN_VAULT.includes(appState ?? "") ? "locked" : "public";
}
