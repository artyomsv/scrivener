import type { ReactElement, ReactNode } from "react";
import styles from "./Disclosure.module.css";
import { Icon } from "./Icon";

export interface DisclosureProps {
  /** The words that are always visible. */
  title: string;
  /** Stands at the end of the row, for example a sum. */
  side?: ReactNode;
  startsOpen?: boolean;
  children: ReactNode;
}

export function Disclosure({
  title,
  side,
  startsOpen = false,
  children,
}: DisclosureProps): ReactElement {
  return (
    <details className={styles["disclosure"]} open={startsOpen}>
      <summary>
        <Icon name="right" />
        <span>{title}</span>
        {side !== undefined && <span className={styles["side"]}>{side}</span>}
      </summary>
      <div className={styles["content"]}>{children}</div>
    </details>
  );
}
