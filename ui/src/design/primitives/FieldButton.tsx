import type { ReactElement } from "react";
import { Button } from "react-aria-components";
import { classes } from "../classes";
import styles from "./Field.module.css";
import { Icon, type IconName } from "./Icon";

export interface FieldButtonProps {
  icon: IconName;
  label: string;
}

/** The button inside a field. The field says what it does, and gives a key for the same. */
export function FieldButton({ icon, label }: FieldButtonProps): ReactElement {
  return (
    <Button className={classes(styles["button"])} aria-label={label}>
      <Icon name={icon} />
    </Button>
  );
}
