import { type ReactElement, useEffect, useState } from "react";
import { useText } from "../../i18n/useText";
import { classes } from "../classes";
import { LOADING_AFTER_MS, useAnnouncer } from "./LiveRegions";
import styles from "./Skeleton.module.css";
import { StatePanel } from "./StatePanel";
import { WorkSquares } from "./WorkSquares";

export interface SkeletonProps {
  /** As many rows as the content will have, max one screen. */
  rows?: number;
  /** The height of a row of the content: 40, 48 or 64 px. */
  size?: "small" | "normal" | "large";
  /** Says what runs, for work that takes longer. Without it there are only the grey rows. */
  title?: string;
  /** What the user can do meanwhile. Only with a title. */
  children?: string | undefined;
  level?: 2 | 3;
}

/** Stands in the place of content that loads. A short wait shows nothing, so the page does not blink. */
export function Skeleton({
  rows = 3,
  size = "small",
  title,
  children,
  level,
}: SkeletonProps): ReactElement {
  const text = useText();
  const word = text("notice.loading");
  const { startLoading } = useAnnouncer();
  const [isShown, setIsShown] = useState(false);

  useEffect(() => startLoading(word), [startLoading, word]);
  useEffect(() => {
    const timer = setTimeout(() => {
      setIsShown(true);
    }, LOADING_AFTER_MS);
    return () => {
      clearTimeout(timer);
    };
  }, []);

  const shapes = (
    <div className={classes(styles["shapes"], styles[size])} aria-hidden="true">
      {Array.from({ length: rows }, (_, row) => (
        <i key={row} />
      ))}
    </div>
  );
  return (
    <div aria-busy="true" className={isShown ? undefined : styles["waiting"]}>
      {title === undefined ? (
        shapes
      ) : (
        <StatePanel title={title} level={level} art={shapes}>
          {children !== undefined && <p>{children}</p>}
          <p className={styles["work"]}>
            <WorkSquares />
            {word}
          </p>
        </StatePanel>
      )}
    </div>
  );
}
