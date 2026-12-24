import { type ReactElement, useEffect, useRef, useState } from "react";
import { useText } from "../../i18n/useText";
import { Icon, type IconName } from "./Icon";
import { IconButton } from "./IconButton";
import styles from "./Toasts.module.css";

/** Part 08, section 6.4 */
const TOAST_MS = 6000;

export interface ToastProps {
  children: string;
  icon: IconName;
  onTimeUp: () => void;
  onClose: () => void;
}

/** Calls back after the time. The time stands still while "isHeld" is true. */
function useCountdown(isHeld: boolean, onTimeUp: () => void): void {
  const left = useRef(TOAST_MS);
  const callBack = useRef(onTimeUp);
  useEffect(() => {
    callBack.current = onTimeUp;
  }, [onTimeUp]);
  useEffect(() => {
    if (isHeld) return undefined;
    const start = Date.now();
    const timer = setTimeout(() => {
      callBack.current();
    }, left.current);
    return () => {
      clearTimeout(timer);
      left.current -= Date.now() - start;
    };
  }, [isHeld]);
}

/** One toast. Pages show it with useToast. */
export function Toast({
  children,
  icon,
  onTimeUp,
  onClose,
}: ToastProps): ReactElement {
  const text = useText();
  const [hasPointer, setHasPointer] = useState(false);
  const [hasFocus, setHasFocus] = useState(false);
  useCountdown(hasPointer || hasFocus, onTimeUp);
  return (
    <li
      className={styles["toast"]}
      onPointerEnter={() => {
        setHasPointer(true);
      }}
      onPointerLeave={() => {
        setHasPointer(false);
      }}
    >
      <span className={styles["plate"]}>
        <Icon name={icon} />
      </span>
      <p>{children}</p>
      <IconButton
        icon="cross"
        label={text("action.close")}
        onPress={onClose}
        onFocusChange={setHasFocus}
      />
    </li>
  );
}
