import type { QueryClient } from "@tanstack/react-query";
import { forgetOpened } from "../api/queryClient";
import { type ReactionPage, registerReactions } from "../api/reactions";
import { endOpenPeriod } from "../session/openPeriod";

/**
 * The reactions that work on each page (part 08, section 3.4). The dialogs and the pages register
 * their own ones. Returns the end of the registration.
 */
export function registerStartReactions(
  client: QueryClient,
  openPage: (page: ReactionPage) => void,
): () => void {
  return registerReactions({
    clear: (what) => {
      endOpenPeriod();
      if (what === "all") client.clear();
      else forgetOpened(client);
    },
    goTo: (page) => {
      openPage(page);
    },
  });
}
