import { type ReactElement, useState } from "react";
import { Button } from "../../design/primitives/Button";
import { NoticeBar } from "../../design/primitives/NoticeBar";
import { useText } from "../../i18n/useText";
import { useMinutesLeft } from "./useMinutesLeft";

export interface WaitProps {
  /** The moment when a new try is possible. */
  end: number;
  onOver: () => void;
  /** The words on the button of the form. */
  label: string;
}

/** After too many tries: the notice, and a button that is off until the time is over. For P02 and P03. */
export function useWaitParts({ end, onOver, label }: WaitProps): {
  notice: ReactElement;
  button: ReactElement;
} {
  const text = useText();
  const minutes = useMinutesLeft(end, onOver);
  // The notice is read aloud when it changes, so its number stays.
  const [first] = useState(minutes);
  return {
    notice: (
      <NoticeBar tone="danger" title={text("unlock.too_many")}>
        {text("unlock.too_many_help", { minutes: first })}
      </NoticeBar>
    ),
    button: (
      <Button
        kind="primary"
        offReason={text("unlock.possible_again", { minutes })}
      >
        {label}
      </Button>
    ),
  };
}
