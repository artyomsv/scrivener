import { type ReactElement, useState } from "react";
import { Button } from "../../design/primitives/Button";
import { NoticeBar } from "../../design/primitives/NoticeBar";
import { useText } from "../../i18n/useText";
import styles from "./UnlockPage.module.css";
import { SECOND, useMinutesLeft } from "./useMinutesLeft";

/** After too many tries: no field, and a button that is off until the time is over. */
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
  const minutes = useMinutesLeft(end, onOver);
  // The notice is read aloud when it changes, so its number stays.
  const [first] = useState(minutes);
  return (
    <>
      <div className={styles["notice"]}>
        <NoticeBar tone="danger" title={text("unlock.too_many")}>
          {text("unlock.too_many_help", { minutes: first })}
        </NoticeBar>
      </div>
      <div className={styles["off"]}>
        <Button
          kind="primary"
          offReason={text("unlock.possible_again", { minutes })}
        >
          {text("action.unlock")}
        </Button>
      </div>
    </>
  );
}
