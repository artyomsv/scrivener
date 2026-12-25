import type { ReactElement } from "react";
import { Button as AriaButton } from "react-aria-components";
import { Icon } from "../../design/primitives/Icon";
import { Menu, type MenuEntry } from "../../design/primitives/Menu";
import { useText } from "../../i18n/useText";
import type { Navigation, NavItem } from "./navigation";
import { NavLink } from "./NavLink";
import styles from "./TabBar.module.css";

/** At the bottom of a phone. The CSS hides it on a wider window. */
export function TabBar({
  navigation: { tabs, more },
}: {
  navigation: Navigation;
}): ReactElement {
  const text = useText();
  function entryOf({ textKey, icon, href }: NavItem): MenuEntry {
    return { label: text(textKey), icon, href };
  }
  const isInMore = more.some(({ isCurrent }) => isCurrent);
  return (
    <nav aria-label={text("nav.main")} className={styles["bar"]}>
      {tabs.map((item) => (
        <NavLink key={item.id} item={item} className={styles["tab"]} />
      ))}
      <Menu
        label={text("nav.more")}
        groups={[
          { entries: more.filter(({ id }) => id !== "logout").map(entryOf) },
          { entries: more.filter(({ id }) => id === "logout").map(entryOf) },
        ]}
        trigger={
          <AriaButton
            className={styles["tab"] ?? ""}
            // The page is behind this button.
            {...(isInMore ? { "aria-current": "true" } : {})}
          >
            <Icon name="menu" />
            <span>{text("nav.more")}</span>
          </AriaButton>
        }
      />
    </nav>
  );
}
