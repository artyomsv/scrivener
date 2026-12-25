import type { IconName } from "../../design/primitives/Icon";
import { type Flags, isOn, navigationOf } from "../flags";
import { decide, type UserState } from "../guard";
import { type NavEntry, type Page, PAGES } from "../pages";

export interface NavItem {
  id: NavEntry | "privacy" | "logout" | "unlock" | "setup";
  textKey: string;
  icon: IconName;
  href: `/${string}`;
  isCurrent: boolean;
}

export interface NavigationFacts {
  page: Page;
  user: UserState;
  /** The flags of GET /api/public-config. */
  features: readonly string[];
  flags: Flags;
}

export interface Navigation {
  search: NavItem | undefined;
  /** The two groups beside the page. */
  main: NavItem[];
  second: NavItem[];
  /** The bar at the bottom of a phone. All other links are in its menu "More". */
  tabs: NavItem[];
  more: NavItem[];
}

export const LOGOUT_PATH = "/api/auth/logout";
export const UNLOCK_PATH = "/unlock";

const ICONS: Readonly<Record<NavEntry, IconName>> = {
  home: "home",
  documents: "document",
  search: "search",
  years: "year",
  analyst: "analyst",
  questions: "help",
  sources: "source",
  activity: "activity",
  settings: "settings",
  admin: "admin",
};

const SECOND = ["activity", "settings", "admin"];
const OPEN_TABS = ["home", "documents", "years", "analyst"];
const LOCKED_TABS = ["setup", "sources", "activity", "settings", "unlock"];

function isPath(path: string): path is `/${string}` {
  return path.startsWith("/");
}

/** The entries that lead somewhere: no page without its role, its flag or its state of the vault. */
function entriesOf(facts: NavigationFacts): NavItem[] {
  const { page, user, features, flags } = facts;
  const isShown =
    decide(page, user) === "page" && isOn(page.pageId, features, flags);
  return navigationOf(PAGES, features, flags, user).flatMap(({ nav, path }) =>
    nav === undefined || !isPath(path)
      ? []
      : [
          {
            id: nav,
            textKey: `nav.${nav}`,
            icon: ICONS[nav],
            href: path,
            isCurrent: isShown && page.nav === nav,
          },
        ],
  );
}

function linkTo(
  { page }: NavigationFacts,
  item: Omit<NavItem, "isCurrent">,
): NavItem {
  return { ...item, isCurrent: page.path === item.href };
}

export function navigationFor(facts: NavigationFacts): Navigation {
  const { appState } = facts.user;
  const entries = entriesOf(facts);
  const logout = linkTo(facts, {
    id: "logout",
    textKey: "action.log_out",
    icon: "export",
    href: LOGOUT_PATH,
  });
  if (appState === "OPEN") {
    const others = entries.filter(({ id }) => id !== "search");
    return {
      search: entries.find(({ id }) => id === "search"),
      main: others.filter(({ id }) => !SECOND.includes(id)),
      second: others.filter(({ id }) => SECOND.includes(id)),
      tabs: entries.filter(({ id }) => OPEN_TABS.includes(id)),
      more: [...entries.filter(({ id }) => !OPEN_TABS.includes(id)), logout],
    };
  }
  const privacy = linkTo(facts, {
    id: "privacy",
    textKey: "page.privacy.title",
    icon: "privacy",
    href: "/privacy",
  });
  const unlock = linkTo(facts, {
    id: "unlock",
    textKey: "action.unlock",
    icon: "lock",
    href: UNLOCK_PATH,
  });
  const setup = linkTo(facts, {
    id: "setup",
    textKey: "page.setup.title",
    icon: "key",
    href: "/setup",
  });
  const hasNoVault = appState === "NO_VAULT" || appState === "SETUP";
  const main = [...(hasNoVault ? [setup] : []), ...entries, privacy, logout];
  const all = appState === "LOCKED" ? [...main, unlock] : main;
  return {
    search: undefined,
    main,
    second: [],
    tabs: all.filter(({ id }) => LOCKED_TABS.includes(id)),
    more: all.filter(({ id }) => !LOCKED_TABS.includes(id)),
  };
}
