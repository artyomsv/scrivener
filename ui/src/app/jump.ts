import type { ReactionPage } from "../api/reactions";
import { keepReturnPath } from "../session/returnPath";
import { RETURN_PATHS } from "./pages";

/** Before the login and the unlock, the app keeps the page that the user wanted. */
export function keepPathBefore(to: ReactionPage, from: string): void {
  if (to === "/welcome" || to === "/unlock") {
    keepReturnPath(from, RETURN_PATHS);
  }
}
