import type { MouseEvent, ReactElement } from "react";
import { Link as AriaLink } from "react-aria-components";
import { Icon, type IconName } from "./Icon";
import styles from "./Link.module.css";

export interface LinkProps {
  /** A path of the app. For another site there is ExternalLink. */
  href: `/${string}` | `#${string}`;
  /** The words of the link. They say where it goes. */
  children: string;
  icon?: IconName;
  /** Runs in place of the jump to the address, for example to move the focus in the page. */
  onFollow?: () => void;
}

export function Link({
  href,
  children,
  icon,
  onFollow,
}: LinkProps): ReactElement {
  return (
    <AriaLink
      href={href}
      className={styles["link"] ?? ""}
      {...(onFollow === undefined
        ? {}
        : {
            // Not "onClick": React Aria calls it for Enter only when the key goes up.
            onClickCapture: (event: MouseEvent) => {
              event.preventDefault();
              onFollow();
            },
          })}
    >
      {icon !== undefined && <Icon name={icon} size="small" />}
      {children}
    </AriaLink>
  );
}
