import type { ReactElement } from "react";
import { useText } from "../../i18n/useText";
import { Button } from "../primitives/Button";
import { Dialog } from "../primitives/Dialog";
import type { LeaveState } from "./useLeaving";

/** Escape means "no change", so the person stays. */
export function LeaveQuestion({
  isAsking,
  onStay,
  onLeave,
}: LeaveState): ReactElement {
  const text = useText();
  return (
    <Dialog
      title={text("form.leave_title")}
      isOpen={isAsking}
      onClose={onStay}
      actions={
        <>
          <Button kind="primary" onPress={onLeave}>
            {text("action.leave")}
          </Button>
          <Button onPress={onStay}>{text("action.stay_here")}</Button>
        </>
      }
    >
      <p>{text("form.leave_text")}</p>
    </Dialog>
  );
}
