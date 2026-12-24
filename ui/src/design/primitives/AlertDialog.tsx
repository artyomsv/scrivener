import type { ReactElement } from "react";
import type { DialogProps } from "./Dialog";
import { DialogFrame } from "./DialogFrame";

export interface AlertDialogProps extends Omit<DialogProps, "size"> {
  /** Only for the lock warning, whose time does not wait (part 08, section 6.4). */
  aboveDialogs?: boolean;
}

/** An urgent message that the app opens by itself. A screen reader reads all of it at once. */
export function AlertDialog(props: AlertDialogProps): ReactElement {
  return <DialogFrame role="alertdialog" {...props} />;
}
