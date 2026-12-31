import { Fragment, type ReactElement, type ReactNode, useId } from "react";
import { Dialog, Modal, ModalOverlay } from "react-aria-components";
import { useText } from "../../i18n/useText";
import { IconButton } from "./IconButton";
import { LayerHeading } from "./LayerHeading";
import { ScrollArea } from "./ScrollArea";
import styles from "./SidePanel.module.css";

export interface SidePanelProps {
  /** The heading. It is the name of the panel too. */
  title: string;
  isOpen: boolean;
  /** The close button or Escape. It means "no change". */
  onClose: () => void;
  children: ReactNode;
  /** The buttons. They stay visible while the content scrolls. */
  actions?: ReactNode;
  /** The step of a flow. Each new value gives the first focus again. */
  step?: string | number;
  /** The first focus goes to the first field and not to the heading. */
  focusField?: boolean;
}

/**
 * A form or details beside the page, on a phone a full page. It is a part of the page and no dialog
 * (part 08, section 6.4). So a dialog can open over it.
 */
export function SidePanel({
  title,
  isOpen,
  onClose,
  children,
  actions,
  step,
  focusField = false,
}: SidePanelProps): ReactElement {
  const text = useText();
  const titleId = useId();
  return (
    <ModalOverlay
      isOpen={isOpen}
      onOpenChange={(next) => {
        if (!next) onClose();
      }}
      className={styles["place"] ?? ""}
    >
      <Modal className={styles["modal"] ?? ""}>
        {/* From "Dialog" comes that the focus stays inside. Its role does not fit. */}
        <Dialog
          aria-labelledby={titleId}
          className={styles["panel"] ?? ""}
          render={(props) => <section {...props} role="complementary" />}
        >
          <Fragment key={step}>
            <header className={styles["header"]}>
              <LayerHeading
                id={titleId}
                focusField={focusField}
                isOpen={isOpen}
              >
                {title}
              </LayerHeading>
              <IconButton
                icon="cross"
                label={text("action.close")}
                onPress={onClose}
              />
            </header>
            <ScrollArea labelledBy={titleId}>
              <div className={styles["content"]}>{children}</div>
            </ScrollArea>
            {actions !== undefined && (
              <footer className={styles["actions"]}>{actions}</footer>
            )}
          </Fragment>
        </Dialog>
      </Modal>
    </ModalOverlay>
  );
}
