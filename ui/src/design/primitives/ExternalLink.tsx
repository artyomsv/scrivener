import type { ReactElement } from "react";
import { Link as AriaLink } from "react-aria-components";
import { useText } from "../../i18n/useText";
import { Icon } from "./Icon";
import styles from "./Link.module.css";

export interface ExternalLinkProps {
  href: `https://${string}`;
  children: string;
  /** Who owns the other site. A screen reader says it. */
  publisher: string;
}

/** Opens a new tab, because leaving the app would drop the opened vault. */
export function ExternalLink({
  href,
  children,
  publisher,
}: ExternalLinkProps): ReactElement {
  const text = useText();
  return (
    <AriaLink
      href={href}
      target="_blank"
      rel="noopener noreferrer"
      className={styles["link"] ?? ""}
    >
      {children}
      <Icon name="external" size="small" />{" "}
      <span className={styles["hint"]}>
        {text("link.opens_site", { publisher })}
      </span>
    </AriaLink>
  );
}
