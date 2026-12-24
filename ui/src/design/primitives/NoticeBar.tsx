import { type ReactElement, type ReactNode, useEffect } from "react";
import { classes } from "../classes";
import { Icon, type IconName } from "./Icon";
import { useAnnouncer } from "./LiveRegions";
import styles from "./NoticeBar.module.css";

/** "success" is only for something that the user has checked. */
export type NoticeTone = "info" | "success" | "warning" | "danger";

const ICONS: Readonly<Record<NoticeTone, IconName>> = {
  info: "info",
  success: "checked",
  warning: "unclear",
  danger: "cross",
};

export interface NoticeBarProps {
  tone: NoticeTone;
  /** What happened, in one sentence. */
  title: string;
  /** What to do. */
  children?: string;
  /** Buttons or links. */
  actions?: ReactNode;
  /** One low row over the full width of the page, for a state of the whole page. */
  slim?: boolean;
}

/** Stays in the page. The tone "danger" is read at once when it appears. */
export function NoticeBar({
  tone,
  title,
  children = "",
  actions,
  slim = false,
}: NoticeBarProps): ReactElement {
  const { announce } = useAnnouncer();
  const spoken = tone === "danger" ? `${title} ${children}`.trim() : "";
  useEffect(() => {
    if (spoken !== "") announce(spoken, "assertive");
  }, [announce, spoken]);
  return (
    <div
      className={classes(
        styles["notice"],
        styles[tone],
        slim && styles["slim"],
      )}
    >
      <Icon name={ICONS[tone]} />
      <p>
        <strong>{title}</strong> {children}
      </p>
      {actions !== undefined && (
        <div className={styles["actions"]}>{actions}</div>
      )}
    </div>
  );
}
