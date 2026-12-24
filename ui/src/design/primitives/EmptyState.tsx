import type { ReactElement, ReactNode } from "react";
import styles from "./EmptyState.module.css";
import { StatePanel } from "./StatePanel";

export interface EmptyStateProps {
  /** Why it is empty. "No data" and "no match for the filter" are two different sentences. */
  title: string;
  children?: string;
  /** One button for the next step. */
  action?: ReactNode;
  level?: 2 | 3;
}

/** An empty field with an empty source: both lines are dashed. */
function EmptyField(): ReactElement {
  return (
    <svg viewBox="0 0 96 96" className={styles["field"]} aria-hidden="true">
      <path d="M2 2H48V48H94V94H2Z" />
      <path d="M63 2H94V33H63Z" />
    </svg>
  );
}

export function EmptyState({
  title,
  children,
  action,
  level,
}: EmptyStateProps): ReactElement {
  return (
    <StatePanel title={title} level={level} art={<EmptyField />}>
      {children !== undefined && <p>{children}</p>}
      {action !== undefined && <div className={styles["action"]}>{action}</div>}
    </StatePanel>
  );
}
