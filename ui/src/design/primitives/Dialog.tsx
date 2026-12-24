import type { ReactElement } from "react";
import { DialogFrame, type DialogFrameProps } from "./DialogFrame";

export type DialogProps = Omit<DialogFrameProps, "role" | "aboveDialogs">;

/** A question or a short task over the page. A flow with several steps stays in one dialog. */
export function Dialog(props: DialogProps): ReactElement {
  return <DialogFrame role="dialog" {...props} />;
}
