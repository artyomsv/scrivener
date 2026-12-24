import type { ReactElement } from "react";
import type { DialogProps } from "./Dialog";
import { DialogFrame } from "./DialogFrame";

export type AlertDialogProps = Omit<DialogProps, "size">;

/** An urgent message that the app opens by itself. A screen reader reads all of it at once. */
export function AlertDialog(props: AlertDialogProps): ReactElement {
  return <DialogFrame role="alertdialog" {...props} />;
}
