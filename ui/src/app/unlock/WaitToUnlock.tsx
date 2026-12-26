import { type ReactElement, useState } from "react";
import { useText } from "../../i18n/useText";
import styles from "./UnlockPage.module.css";
import { SECOND } from "./useMinutesLeft";
import { useWaitParts } from "./useWaitParts";

/** In the place of the form after too many tries. */
export function WaitToUnlock({
  seconds,
  onOver,
}: {
  /** "Retry-After" of the answer. */
  seconds: number;
  onOver: () => void;
}): ReactElement {
  const text = useText();
  const [end] = useState(() => Date.now() + seconds * SECOND);
  const { notice, button } = useWaitParts({
    end,
    onOver,
    label: text("action.unlock"),
  });
  return (
    <>
      <div className={styles["notice"]}>{notice}</div>
      <div className={styles["off"]}>{button}</div>
    </>
  );
}
