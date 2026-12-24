import type { ReactElement } from "react";
import { Button as AriaButton } from "react-aria-components";
import { Icon, type IconName } from "./Icon";
import styles from "./IconButton.module.css";
import { Tooltip } from "./Tooltip";

export interface IconButtonProps {
  icon: IconName;
  /** The name for a screen reader. Others see it in the tooltip, because no word is visible. */
  label: string;
  onPress?: () => void;
  onFocusChange?: (isFocused: boolean) => void;
}

export function IconButton({
  icon,
  label,
  onPress,
  onFocusChange,
}: IconButtonProps): ReactElement {
  return (
    <Tooltip text={label}>
      <AriaButton
        aria-label={label}
        // The tooltip has the same words as the name. Without this they are read twice.
        aria-describedby=""
        className={styles["button"] ?? ""}
        {...(onPress === undefined ? {} : { onPress })}
        {...(onFocusChange === undefined ? {} : { onFocusChange })}
      >
        <Icon name={icon} />
      </AriaButton>
    </Tooltip>
  );
}
