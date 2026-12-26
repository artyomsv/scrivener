import type { ReactElement } from "react";
import { Button } from "../../design/primitives/Button";
import { Dialog } from "../../design/primitives/Dialog";
import { useText } from "../../i18n/useText";

/** Asks once, because it also locks the other devices (part 08, section 6.2). */
export function LockEverywhere({
  isOpen,
  onClose,
  onLock,
}: {
  isOpen: boolean;
  onClose: () => void;
  onLock: () => void;
}): ReactElement {
  const text = useText();
  return (
    <Dialog
      title={text("lock.everywhere_question")}
      isOpen={isOpen}
      onClose={onClose}
      actions={
        <>
          <Button kind="primary" onPress={onLock}>
            {text("action.lock_everywhere")}
          </Button>
          <Button onPress={onClose}>{text("action.cancel")}</Button>
        </>
      }
    >
      <p>{text("lock.everywhere_help")}</p>
    </Dialog>
  );
}
