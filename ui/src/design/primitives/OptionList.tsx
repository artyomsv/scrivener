import type { ReactElement } from "react";
import { ListBox, ListBoxItem, Popover } from "react-aria-components";
import { classes } from "../classes";
import choice from "./Choice.module.css";
import { Icon } from "./Icon";
import styles from "./OptionList.module.css";

export interface Option {
  /** Each value of a list is there once. */
  value: string;
  label: string;
  /** How many things have this value, for a filter. */
  count?: number | undefined;
}

export interface OptionListProps {
  options: readonly Option[];
  /** A box before each option, because a person can choose more than one. */
  multiple?: boolean;
}

/** The list that opens below a Select, a ComboBox or a MultiSelect. */
export function OptionList({
  options,
  multiple = false,
}: OptionListProps): ReactElement {
  return (
    <Popover
      className={classes(styles["popover"], multiple && styles["multiple"])}
      offset={4}
      maxHeight={352}
    >
      <ListBox className={classes(styles["list"])}>
        {options.map(({ value, label, count }) => (
          <ListBoxItem
            key={value}
            id={value}
            textValue={label}
            className={classes(styles["option"])}
          >
            {multiple && (
              <span className={classes(choice["box"], choice["pick"])} />
            )}
            <span className={styles["label"]}>{label}</span>
            {count !== undefined && (
              <span className={styles["count"]}>{count}</span>
            )}
            {!multiple && (
              <span className={styles["tick"]}>
                <Icon name="tick" size="small" />
              </span>
            )}
          </ListBoxItem>
        ))}
      </ListBox>
    </Popover>
  );
}
