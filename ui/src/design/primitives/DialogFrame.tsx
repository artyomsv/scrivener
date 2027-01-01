import { Fragment, type ReactElement, type ReactNode, useId } from "react";
import {
  Dialog as AriaDialog,
  Modal,
  ModalOverlay,
} from "react-aria-components";
import { classes } from "../classes";
import styles from "./DialogFrame.module.css";
import { LayerHeading } from "./LayerHeading";
import { useOnlyDialog } from "./onlyDialog";
import { ScrollArea } from "./ScrollArea";

export interface DialogFrameProps {
  role: "dialog" | "alertdialog";
  /** The heading. It is the name of the dialog too. */
  title: string;
  /** While another dialog is open, this one waits. */
  isOpen: boolean;
  /** Escape. It means "no change". A click outside does nothing. */
  onClose: () => void;
  children: ReactNode;
  /** The buttons. They stay visible while the content scrolls. */
  actions: ReactNode;
  /** The step of a flow in one dialog. Each new value gives the first focus again. */
  step?: string | number;
  /** The first focus goes to the first field and not to the heading. */
  focusField?: boolean;
  /** "large" is wider and, on a phone, a full page. */
  size?: "normal" | "large";
  /** All buttons have the same size. */
  evenActions?: boolean;
  /** Opens above another dialog and does not wait. */
  aboveDialogs?: boolean;
}

/** The frame that Dialog and AlertDialog share (part 08, section 14). */
export function DialogFrame({
  role,
  title,
  isOpen,
  onClose,
  children,
  actions,
  step,
  focusField = false,
  size = "normal",
  evenActions = false,
  aboveDialogs = false,
}: DialogFrameProps): ReactElement {
  const titleId = useId();
  const contentId = useId();
  const { isShown, opener } = useOnlyDialog(isOpen, aboveDialogs, titleId);
  const isLarge = size === "large";
  return (
    <ModalOverlay
      isOpen={isShown}
      onOpenChange={(next) => {
        if (!next) onClose();
      }}
      restoreFocus={opener}
      className={classes(styles["overlay"], isLarge && styles["largeOverlay"])}
    >
      <div className={styles["scrim"]} />
      <Modal className={classes(styles["modal"], isLarge && styles["large"])}>
        <AriaDialog
          role={role}
          aria-labelledby={titleId}
          className={styles["dialog"] ?? ""}
          {...(role === "alertdialog" ? { "aria-describedby": contentId } : {})}
        >
          <Fragment key={step}>
            <ScrollArea labelledBy={titleId}>
              <div className={styles["content"]}>
                <LayerHeading
                  id={titleId}
                  focusField={focusField}
                  isOpen={isShown}
                >
                  {title}
                </LayerHeading>
                <div id={contentId} className={styles["text"]}>
                  {children}
                </div>
              </div>
            </ScrollArea>
            <footer
              className={classes(
                styles["actions"],
                evenActions && styles["even"],
              )}
            >
              {actions}
            </footer>
          </Fragment>
        </AriaDialog>
      </Modal>
    </ModalOverlay>
  );
}
