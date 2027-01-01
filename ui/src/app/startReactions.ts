import type { QueryClient } from "@tanstack/react-query";
import { forgetOpened } from "../api/queryClient";
import { READS } from "../api/queryKeys";
import { type ReactionPage, registerReactions } from "../api/reactions";
import { isLoggedIn } from "../session/lockPage";
import { endOpenPeriod } from "../session/openPeriod";
import { dropFilesAtLogout } from "../session/filesAtLogout";
import { tellTabs } from "../session/tabMessages";
import { lockAsTold } from "./lockAsTold";
import { keepEndReason, userOf } from "./vaultTimes";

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
      if (what === "opened") {
        keepEndReason(userOf(client));
        lockAsTold(client);
        return;
      }
      // Two calls can get this answer. The other tabs must hear it once.
      const wasLoggedIn = isLoggedIn(client);
      dropFilesAtLogout();
      endOpenPeriod();
      forgetOpened(client);
      client.clear();
      if (wasLoggedIn) tellTabs("logged-out");
    },
    goTo: (page) => {
      // The code says that the state of the user is another one than the app thinks.
      void client.invalidateQueries({ queryKey: READS["/api/me"] });
      openPage(page);
    },
  });
}
