import type { ReactElement } from "react";
import {
  LockState,
  type VaultActions,
  type VaultView,
} from "../../design/domain/LockState";
import { useText } from "../../i18n/useText";
import { HOME, type NavEntry } from "../pages";
import { Logo } from "./Logo";
import { type Navigation, LOGOUT_PATH, type NavItem } from "./navigation";
import { NavLink } from "./NavLink";
import styles from "./SideNavigation.module.css";

/** A short text for an entry, only with a number that the service gave. */
export type NavNotes = Readonly<Partial<Record<NavEntry, string>>>;

export interface SideNavigationProps {
  navigation: Navigation;
  notes: NavNotes;
  /** Undefined: the user has no vault yet. */
  vault: VaultView | undefined;
  actions: VaultActions;
}

function NavList({
  items,
  notes,
}: {
  items: readonly NavItem[];
  notes: NavNotes;
}): ReactElement | null {
  if (items.length === 0) return null;
  const all: Readonly<Partial<Record<string, string>>> = notes;
  return (
    <ul>
      {items.map((item) => (
        <li key={item.id}>
          <NavLink item={item} className={styles["link"]} note={all[item.id]} />
        </li>
      ))}
    </ul>
  );
}

/**
 * Beside the page on a tablet and a desktop. On a phone it is the bar above the page, and TabBar has the
 * links. Only the CSS chooses.
 */
export function SideNavigation({
  navigation: { search, main, second },
  notes,
  vault,
  actions,
}: SideNavigationProps): ReactElement {
  const text = useText();
  const lock = { actions, logoutPath: LOGOUT_PATH } as const;
  return (
    <header className={styles["header"]}>
      <Logo href={HOME} narrow />
      <nav aria-label={text("nav.main")} className={styles["nav"]}>
        {search !== undefined && (
          <NavLink item={search} className={styles["search"]} />
        )}
        <NavList items={main} notes={notes} />
        <NavList items={second} notes={notes} />
      </nav>
      {vault !== undefined && (
        <>
          <div className={styles["box"]}>
            <LockState vault={vault} look="box" {...lock} />
          </div>
          <div className={styles["chip"]}>
            <LockState vault={vault} look="chip" {...lock} />
          </div>
        </>
      )}
    </header>
  );
}
