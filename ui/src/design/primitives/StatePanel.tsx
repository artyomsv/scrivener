import type { ReactElement, ReactNode } from "react";
import { classes } from "../classes";
import styles from "./StatePanel.module.css";

export interface StatePanelProps {
  title: string;
  /** The level of the title in the page. It looks the same. */
  level?: 2 | 3 | undefined;
  /** Stands above the title. */
  art: ReactNode;
  bad?: boolean;
  children?: ReactNode;
}

/** The white field of EmptyState, ErrorPanel and Skeleton. Pages use these three. */
export function StatePanel({
  title,
  level = 2,
  art,
  bad = false,
  children,
}: StatePanelProps): ReactElement {
  const Heading = level === 2 ? "h2" : "h3";
  return (
    <div className={classes(styles["panel"], bad && styles["bad"])}>
      {art}
      <Heading className={styles["title"]}>{title}</Heading>
      {children}
    </div>
  );
}
