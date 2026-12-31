import { type ReactElement, useState } from "react";
import { LeaveQuestion } from "../../design/forms/LeaveQuestion";
import { AlertDialog } from "../../design/primitives/AlertDialog";
import { Button } from "../../design/primitives/Button";
import { Dialog } from "../../design/primitives/Dialog";
import { SidePanel } from "../../design/primitives/SidePanel";
import { useText } from "../../i18n/useText";
import { FreshCheckDialog } from "../freshCheck/FreshCheckDialog";
import { useFreshCheck } from "../freshCheck/useFreshCheck";
import styles from "./ComponentPage.module.css";
import { Sample } from "./Sample";

interface LayerProps {
  isOpen: boolean;
  onClose: () => void;
}

const FACTS = Array.from(
  { length: 12 },
  (_, index) =>
    `TEST-Paper-${String(index + 1)}.pdf, 1970, 1 page. Its text is sent, its file name is not.`,
);

/** The words of design/reference/dialogs/delete-document and delete-frozen-used. */
function DeleteQuestion({
  isOpen,
  onClose,
  onDelete,
}: LayerProps & { onDelete: () => void }): ReactElement {
  const text = useText();
  const [step, setStep] = useState<1 | 2>(1);

  function close(): void {
    setStep(1);
    onClose();
  }

  return (
    <Dialog
      title="Delete TEST-Praemien-P1.pdf?"
      isOpen={isOpen}
      onClose={close}
      step={step}
      actions={
        <>
          <Button
            kind="danger"
            onPress={() => {
              if (step === 1) {
                setStep(2);
                return;
              }
              onDelete();
              close();
            }}
          >
            {step === 1 ? "Delete document" : "Delete document anyway"}
          </Button>
          <Button onPress={close}>{text("action.cancel")}</Button>
        </>
      }
    >
      {step === 1 ? (
        <>
          <p>
            The file, its text and its values are deleted. Backups keep locked
            copies for max 35 days, or longer when the backup job stops.
          </p>
          <p>
            Text was sent to TEST AI Provider. Storage time there: not stored.
          </p>
        </>
      ) : (
        <p>
          A frozen return uses this document. The frozen copy stays, but the
          original is gone.
        </p>
      )}
    </Dialog>
  );
}

/** The words of design/reference/dialogs/lock-warning. */
function Warning({ isOpen, onClose }: LayerProps): ReactElement {
  const text = useText();
  return (
    <AlertDialog
      title="Your vault locks soon"
      isOpen={isOpen}
      onClose={onClose}
      aboveDialogs
      actions={
        <>
          <Button kind="primary" onPress={onClose}>
            {text("action.stay_open")}
          </Button>
          <Button onPress={onClose}>{text("action.lock_now")}</Button>
        </>
      }
    >
      <p>It locks at 14:07, in 2 minutes, because nothing was done.</p>
      <p>Unsaved input on this page will be lost.</p>
    </AlertDialog>
  );
}

function LongDialog({ isOpen, onClose }: LayerProps): ReactElement {
  const text = useText();
  return (
    <Dialog
      title="Send these documents to the analyst?"
      isOpen={isOpen}
      onClose={onClose}
      size="large"
      evenActions
      actions={
        <>
          <Button kind="primary" onPress={onClose}>
            Send and start
          </Button>
          <Button onPress={onClose}>{text("action.cancel")}</Button>
        </>
      }
    >
      {FACTS.map((fact) => (
        <p key={fact}>{fact}</p>
      ))}
    </Dialog>
  );
}

function Panel({
  isOpen,
  onClose,
  onAsk,
}: LayerProps & { onAsk: () => void }): ReactElement {
  const text = useText();
  return (
    <SidePanel
      title="Change details"
      isOpen={isOpen}
      onClose={onClose}
      actions={
        <>
          <Button kind="primary" onPress={onClose}>
            {text("action.save")}
          </Button>
          <Button onPress={onClose}>{text("action.cancel")}</Button>
        </>
      }
    >
      <p>The year that the paper is for, not the date of the scan.</p>
      <div>
        <Button onPress={onAsk}>Delete this document</Button>
      </div>
    </SidePanel>
  );
}

const LAYERS = [
  "question",
  "warning",
  "long dialog",
  "side panel",
  "leave question",
  "fresh check",
] as const;
type Layer = (typeof LAYERS)[number];

/** Dialogs and the side panel. Each one opens with its button. */
export function DialogSamples(): ReactElement {
  const [layer, setLayer] = useState<Layer>();
  const [isAsking, setAsking] = useState(false);
  const [isWarned, setWarned] = useState(false);
  const [deleted, setDeleted] = useState(0);
  const { asked, confirm } = useFreshCheck();

  function close(): void {
    setLayer(undefined);
  }

  return (
    <Sample title="Dialogs and side panel">
      <div className={styles["row"]}>
        {LAYERS.map((each) => (
          <Button
            key={each}
            size="small"
            onPress={() => {
              if (each !== "fresh check") {
                setLayer(each);
                return;
              }
              // The words of design/reference/dialogs/fresh-check.
              void confirm(
                {
                  purpose: "EXPORT",
                  words: "You want to export all your documents.",
                },
                () => Promise.resolve(),
              );
            }}
          >
            {`Open the ${each}`}
          </Button>
        ))}
        <Button
          size="small"
          onPress={() => {
            setLayer("question");
            // The real warning comes from a timer too.
            setTimeout(() => {
              setWarned(true);
            }, 500);
          }}
        >
          A warning over a question
        </Button>
      </div>
      <p>{`Deleted: ${String(deleted)}`}</p>
      <DeleteQuestion
        isOpen={layer === "question" || isAsking}
        onClose={() => {
          if (isAsking) setAsking(false);
          else close();
        }}
        onDelete={() => {
          setDeleted(deleted + 1);
        }}
      />
      <Warning
        isOpen={layer === "warning" || isWarned}
        onClose={() => {
          if (isWarned) setWarned(false);
          else close();
        }}
      />
      <LongDialog isOpen={layer === "long dialog"} onClose={close} />
      <Panel
        isOpen={layer === "side panel"}
        onClose={close}
        onAsk={() => {
          setAsking(true);
        }}
      />
      <FreshCheckDialog appName="TEST app" asked={asked} />
      <LeaveQuestion
        isAsking={layer === "leave question"}
        onStay={close}
        onLeave={close}
      />
    </Sample>
  );
}
