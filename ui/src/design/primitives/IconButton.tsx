import type { ReactElement } from "react";
import { Button as AriaButton } from "react-aria-components";
import { Icon, type IconName } from "./Icon";
import styles from "./IconButton.module.css";

export interface IconButtonProps {
  icon: IconName;
  /** The name for a screen reader, because no word is visible. */
  label: string;
  onPress?: () => void;
}

export function IconButton({
  icon,
  label,
  onPress,
}: IconButtonProps): ReactElement {
  return (
    <AriaButton
      aria-label={label}
      className={styles["button"] ?? ""}
      {...(onPress === undefined ? {} : { onPress })}
    >
      <Icon name={icon} />
    </AriaButton>
  );
}
