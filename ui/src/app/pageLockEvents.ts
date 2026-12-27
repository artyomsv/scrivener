import type { QueryClient } from "@tanstack/react-query";
import { onClearFault } from "../api/openedData";
import { chooseLanguage } from "../i18n/language";
import { switchLanguage } from "../i18n/switchLanguage";
import { endPageLock, lockedPage, setLockedPage } from "../session/lockedPage";
import {
  clearPage,
  isLoggedIn,
  isLoggedOut,
  isPageLocked,
  lockPage,
} from "../session/lockPage";
import {
  dropReturnPath,
  isPathOf,
  keepStartReason,
} from "../session/returnPath";
import { onTabMessage, type TabMessage } from "../session/tabMessages";
import { loadAgain, openPath } from "./browserPage";
import { ROOT_HANDLERS } from "./errors/supportFacts";
import { holdForLogout } from "./logOut";
import { PAGES } from "./pages";
import { readPreference, readTheme, switchTheme } from "./preferences";
import { meQuery } from "./startQueries";
import { keepEndReason, userOf } from "./vaultTimes";

function isForEverybody(path: string): boolean {
  return PAGES.some((page) => page.needs === "A" && isPathOf(page.path, path));
}

/** The page is loaded again, so nothing of the old user stays in the memory. */
function leave(client: QueryClient): void {
  // The page holds nothing of a user. Without this, two tabs could load each other again and again.
  if (isLoggedOut(client)) return;
  const path = window.location.pathname;
  const isOpenToAll = isForEverybody(path);
  if (isOpenToAll && !isLoggedIn(client)) return;
  holdForLogout();
  lockPage(client, "OTHER_TAB");
  dropReturnPath();
  if (isOpenToAll) {
    if (path === "/welcome") keepStartReason("LOGIN_ENDED");
    loadAgain();
    return;
  }
  // The logout of the other tab may still run. With this reason, the welcome page stays and does not poll.
  keepStartReason("LOGIN_ENDED");
  openPath("/welcome");
}

function showPreferences(): void {
  switchTheme(readTheme());
  void switchLanguage(
    chooseLanguage({
      stored: readPreference("lang"),
      browser: navigator.languages,
    }),
  );
}

/** Part 08, section 4: the messages of the other tabs, and the button "Back" of the browser. */
export function listenForLocks(client: QueryClient): () => void {
  function hear(message: TabMessage): void {
    switch (message) {
      case "locked":
        if (isPageLocked(client)) {
          // A second lock would stop the lock call of this tab. The new object says that this lock is a
          // newer one: an answer "OPEN" that comes now must not end it (watchVaultEnd).
          setLockedPage({ ...lockedPage() });
        } else {
          // The message has no reason, and the person can have locked in the last second.
          keepEndReason(userOf(client), 0);
          lockPage(client, "OTHER_TAB");
        }
        // Only the service knows if the vault is locked. Until it says so, the page reads nothing.
        void client.invalidateQueries({ queryKey: meQuery.queryKey });
        break;
      case "opened":
        // The cookie belongs to the browser, so one unlock opens all tabs.
        endPageLock();
        void client.invalidateQueries({ queryKey: meQuery.queryKey });
        break;
      case "logged-out":
        leave(client);
        break;
      case "preferences":
        showPreferences();
    }
  }

  // The browser can keep the whole page for its button "Back", also after a lock or a logout.
  function hide({ persisted }: PageTransitionEvent): void {
    if (!persisted) return;
    clearPage(client, () => {
      setLockedPage({ isLocked: false, isAway: true });
    });
  }
  function show({ persisted }: PageTransitionEvent): void {
    if (persisted) loadAgain();
  }

  // Keeps the class of the fault in memory, and nothing of its message. No screen shows it.
  onClearFault(ROOT_HANDLERS.onCaughtError);
  const end = onTabMessage(hear);
  window.addEventListener("pagehide", hide);
  window.addEventListener("pageshow", show);
  return () => {
    end();
    window.removeEventListener("pagehide", hide);
    window.removeEventListener("pageshow", show);
  };
}
