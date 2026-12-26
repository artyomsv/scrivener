import type { ReactionPage } from "../api/reactions";
import type { RouteHandle } from "./pages";

// Part 08, section 2.3. This only chooses the page that helps the user. It protects nothing: anybody can
// change the code in the own browser. The service checks the login, the role and the vault at each call.

/** The facts of GET /api/me. Both are texts, because a newer service can send a value that nobody here knows. */
export interface UserState {
  appState: string;
  roles: readonly string[];
}

/** "unknown": the service sent a state of a newer version. A path: the user goes there. */
export type Decision = "page" | "not_found" | "unknown" | ReactionPage;

const LOGGED_IN = ["NO_VAULT", "SETUP", "LOCKED", "OPEN", "CLOSING"];

/** The service answers these pages while the account is being deleted. */
const OPEN_IN_CLOSING = ["P21", "P22", "P24", "P25", "P27"];

export function decide(
  { pageId, needs }: Pick<RouteHandle, "pageId" | "needs">,
  { appState, roles }: UserState,
): Decision {
  if (needs === "A") return "page";
  if (appState === "ANONYMOUS") return "/welcome";
  if (!LOGGED_IN.includes(appState)) return "unknown";
  if (appState === "CLOSING") {
    return OPEN_IN_CLOSING.includes(pageId) ? "page" : "/settings/account";
  }
  const hasVault = appState === "LOCKED" || appState === "OPEN";
  // The set-up is over, and only the vault code goes on from here.
  if (pageId === "P02" && appState === "LOCKED") return "/unlock";
  switch (needs) {
    case "L":
      return "page";
    case "CE":
      return roles.includes("corpus-editor") ? "page" : "not_found";
    case "OP":
      return roles.includes("operator") ? "page" : "not_found";
    case "S":
      return hasVault ? "page" : "/setup";
    case "V":
      if (!hasVault) return "/setup";
      return appState === "OPEN" ? "page" : "/unlock";
  }
}

export function isJump(decision: Decision): decision is ReactionPage {
  return decision.startsWith("/");
}
