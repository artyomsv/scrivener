import type { ReactElement } from "react";
import { Button as AriaButton } from "react-aria-components";
import { Icon } from "./Icon";
import styles from "./SortButton.module.css";
import type { Sort } from "./tableTypes";

export interface SortButtonProps {
  /** The word of the column. */
  children: string;
  /** Undefined: the rows are not sorted by this column. */
  direction: Sort["direction"] | undefined;
  /** The direction in words, if nothing else says it. The head of a table has "aria-sort". */
  directionLabel?: string | undefined;
  onPress: () => void;
}

export function SortButton({
  children,
  direction,
  directionLabel,
  onPress,
}: SortButtonProps): ReactElement {
  return (
    <AriaButton className={styles["button"] ?? ""} onPress={onPress}>
      {children}
      {/* Else a screen reader can join the two words. */}
      {directionLabel !== undefined && " "}
      {direction !== undefined && (
        <Icon
          name={direction === "ascending" ? "up" : "down"}
          size="small"
          {...(directionLabel === undefined ? {} : { label: directionLabel })}
        />
      )}
    </AriaButton>
  );
}
