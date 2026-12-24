import type { ReactElement } from "react";
import { Link as AriaLink } from "react-aria-components";
import styles from "./Tabs.module.css";

export interface LinkTabEntry {
  href: `/${string}` | `#${string}`;
  label: string;
  count?: number;
}

export interface LinkTabsProps {
  /** The name of the navigation. */
  label: string;
  links: readonly LinkTabEntry[];
  /** The href of the page that is open. */
  current: string;
}

/** Links that look like tabs. Each one is a page with an own address. */
export function LinkTabs({
  label,
  links,
  current,
}: LinkTabsProps): ReactElement {
  return (
    <nav className={styles["tabs"]} aria-label={label}>
      {links.map(({ href, label: name, count }) => (
        <AriaLink
          key={href}
          href={href}
          className={styles["tab"] ?? ""}
          {...(href === current ? { "aria-current": "page" } : {})}
        >
          {name}
          {count !== undefined && (
            <>
              {" "}
              <span>{count}</span>
            </>
          )}
        </AriaLink>
      ))}
    </nav>
  );
}
