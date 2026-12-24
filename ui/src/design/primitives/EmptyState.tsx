import type { ReactElement, ReactNode } from "react";
import { EmptyField } from "./EmptyField";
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
