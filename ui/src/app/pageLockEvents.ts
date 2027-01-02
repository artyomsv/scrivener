import { hashKey, type QueryClient } from "@tanstack/react-query";
import { onClearFault } from "../api/openedData";
import { forgetPerson } from "../api/queryClient";
import { chooseLanguage } from "../i18n/language";
import { followLanguage } from "../i18n/switchLanguage";
import { endPageLock, lockedPage, setLockedPage } from "../session/lockedPage";
import {
  clearPage,
  isLoggedIn,
  isLoggedOut,
  isPageLocked,
  isPageOpen,
  lockPage,
} from "../session/lockPage";
import { dropFilesAtLogout } from "../session/filesAtLogout";
import {
  dropDeletionEnd,
  dropOldDeletionEnd,
  dropReturnPath,
  isPathOf,
  keepStartReason,
} from "../session/returnPath";
import { onTabMessage, type TabMessage } from "../session/tabMessages";
import { loadAgain, openPath } from "./browserPage";
import { ROOT_HANDLERS } from "./errors/supportFacts";
import { isLeaving } from "../session/leaving";
import { holdForLogout } from "./logOut";
import { PAGES } from "./pages";
import { readPreference, readTheme, switchTheme } from "./preferences";
import { meQuery } from "./startQueries";
import { keepEndReason, userOf } from "./vaultTimes";

const ME_HASH = hashKey(meQuery.queryKey);

function isForEverybody(path: string): boolean {
  return PAGES.some((page) => page.needs === "A" && isPathOf(page.path, path));
}

/** The page is loaded again, so nothing of the old user stays in the memory. */
function leave(client: QueryClient): void {
  // The next page comes already. A second load would stop the logout of this tab, and change its reason.
  if (isLeaving(client)) return;
  // The page holds nothing of a user. Without this, two tabs could load each other again and again.
  if (isLoggedOut(client)) return;
  const path = window.location.pathname;
  const isOpenToAll = isForEverybody(path);
  if (isOpenToAll && !isLoggedIn(client)) return;
  holdForLogout(client);
  lockPage(client, "OTHER_TAB");
  dropReturnPath();
  dropFilesAtLogout();
  if (isOpenToAll) {
    if (path === "/welcome") keepStartReason("LOGIN_ENDED");
    loadAgain();
    return;
  }
  // The logout of the other tab may still run. With this reason, the welcome page stays and does not poll.
  keepStartReason("LOGIN_ENDED");
  openPath("/welcome");
}

/**
 * All tabs have one login. When the mark of the login changes, another person has logged in, or the same
 * person again, and this page never heard of a lock. What it holds of the open vault and of the person goes
 * at once, and it reads it again with the login of now. The files that wait have their own guard (session/fileOwner.ts).
 */
function watchLogin(client: QueryClient): () => void {
  let known: string | undefined;
  return client.getQueryCache().subscribe((event) => {
    if (event.query.queryHash !== ME_HASH) return;
    const me = client.getQueryData(meQuery.queryKey);
    const mark = me?.loginMark;
    if (me === undefined || mark === undefined) return;
    // An answer of now, also of a poll (vaultTimes.ts). The note can be older than this page.
    if (event.type === "updated" && event.action.type === "success") {
      dropOldDeletionEnd(mark, me.appState === "CLOSING");
    }
    if (mark === known) return;
    const isOther = known !== undefined;
    known = mark;
    if (!isOther) return;
    // It was a deletion of the login before.
    dropDeletionEnd();
    forgetPerson(client);
    clearPage(client, () => undefined);
    // What the page shows now has no data any more.
    void client.refetchQueries({
      queryKey: ["login"],
      type: "active",
      predicate: ({ state }) => state.data === undefined,
    });
  });
}

function showPreferences(): void {
  switchTheme(readTheme());
  // Without the texts, this tab keeps its language. The tab with the press has them.
  void followLanguage(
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
        // This tab knows of no lock, so it has missed one. The person who unlocked can be another one: what
        // the page holds of the open vault goes, and the page reads it again with the login of now.
        if (isPageOpen(client)) clearPage(client, () => undefined);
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
  const endLogin = watchLogin(client);
  window.addEventListener("pagehide", hide);
  window.addEventListener("pageshow", show);
  return () => {
    end();
    endLogin();
    window.removeEventListener("pagehide", hide);
    window.removeEventListener("pageshow", show);
  };
}
