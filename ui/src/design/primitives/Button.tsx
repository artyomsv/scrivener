import { type ReactElement, useId, useRef } from "react";
import { Button as AriaButton } from "react-aria-components";
import { classes } from "../classes";
import styles from "./Button.module.css";
import { Icon, type IconName } from "./Icon";
import { WorkSquares } from "./WorkSquares";

export type ButtonKind = "primary" | "secondary" | "quiet" | "danger";

export interface ButtonProps {
  /** The words on the button. They say what happens. */
  children: string;
  /** The full name for a screen reader. It holds the words on the button. */
  label?: string | undefined;
  /** Each view has max one primary button. */
  kind?: ButtonKind;
  /** "small" is for dense rows: 44 px high instead of 48 px. */
  size?: "normal" | "small";
  icon?: IconName;
  iconAfter?: IconName;
  /** As wide as its container. */
  block?: boolean;
  type?: "button" | "submit";
  /** The ID of the form that a submit button belongs to, if it stands outside of it. */
  form?: string | undefined;
  /** The work of this button runs. A press does nothing, and the button keeps the focus. */
  busy?: boolean;
  /** Why a press does nothing now. The button keeps the focus, and the reason stands beside it. */
  offReason?: string | undefined;
  /** The same, if a visible text already gives the reason: the ID of this text. */
  offReasonId?: string | undefined;
  onPress?: () => void;
}

export function Button({
  children,
  label,
  kind = "secondary",
  size = "normal",
  icon,
  iconAfter,
  block = false,
  type = "button",
  form,
  busy = false,
  offReason,
  offReasonId,
  onPress,
}: ButtonProps): ReactElement {
  const ownId = useId();
  const hasReason = offReason !== undefined;
  const isOff = hasReason || offReasonId !== undefined;
  const isBusy = busy && !isOff;
  /** A press that began while the button was off does nothing, also when the button is on at its end. */
  const beganOn = useRef(false);
  const startPress = (): void => {
    beganOn.current = !isOff;
  };
  const endPress = (): void => {
    const isMeant = beganOn.current && !isOff;
    beganOn.current = false;
    if (isMeant) onPress?.();
  };
  // The same elements in each state, so a button that turns off does not lose the focus.
  return (
    <span className={hasReason ? styles["withReason"] : styles["alone"]}>
      <AriaButton
        className={classes(
          styles["button"],
          styles[kind],
          size === "small" && styles["small"],
          block && styles["block"],
          isOff && styles["off"],
        )}
        type={isOff ? "button" : type}
        isPending={isBusy}
        {...(form === undefined ? {} : { form })}
        {...(label === undefined ? {} : { "aria-label": label })}
        {...(isOff
          ? { "aria-disabled": true, "aria-describedby": offReasonId ?? ownId }
          : {})}
        onPressStart={startPress}
        onPress={endPress}
      >
        {isBusy && <WorkSquares />}
        {!isBusy && icon !== undefined && <Icon name={icon} />}
        {children}
        {iconAfter !== undefined && <Icon name={iconAfter} />}
      </AriaButton>
      {hasReason && (
        <span id={ownId} className={styles["reason"]}>
          {offReason}
        </span>
      )}
    </span>
  );
}
