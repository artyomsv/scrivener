import type { ReactElement } from "react";
import { Link as AriaLink } from "react-aria-components";
import { Icon, type IconName } from "./Icon";
import styles from "./Link.module.css";

export interface LinkProps {
  /** A path of the app. For another site there is ExternalLink. */
  href: `/${string}` | `#${string}`;
  /** The words of the link. They say where it goes. */
  children: string;
  icon?: IconName;
}

export function Link({ href, children, icon }: LinkProps): ReactElement {
  return (
    <AriaLink href={href} className={styles["link"] ?? ""}>
      {icon !== undefined && <Icon name={icon} size="small" />}
      {children}
    </AriaLink>
  );
}
