import { type ReactElement, useEffect, useState } from "react";
import { flushSync } from "react-dom";
import { Button } from "../../design/primitives/Button";
import { ButtonLink } from "../../design/primitives/ButtonLink";
import { Dialog } from "../../design/primitives/Dialog";
import { useText } from "../../i18n/useText";
import { LOGOUT_PATH } from "../shell/navigation";
import type { SetupPart } from "./parts";

/**
 * What comes next time. The page cannot know if a code or key works: its test can still run, its answer can
 * be lost, and another tab can have tested it. So no sentence here says that it is lost, or tells the person
 * to delete a code or to destroy a paper.
 */
const NEXT: Readonly<Partial<Record<SetupPart, string>>> = {
  SHOWN: "setup.stop_code",
  CHECK: "setup.stop_code",
  CONTINUE: "setup.stop_with_code",
  KEY_ENDED: "setup.stop_with_code",
  KEY_HIDDEN: "setup.stop_with_code",
  KEY_SHOWN: "setup.stop_key",
  KEY_CHECK: "setup.stop_key",
  WARNING: "setup.stop_ready",
};

/** "Stop and continue later" says what the logout does, before it happens. */
export function StopSetup({ part }: { part: string }): ReactElement {
  const text = useText();
  const [isOpen, setOpen] = useState(false);
  const [isLeaving, setLeaving] = useState(false);

  useEffect(() => {
    if (!isLeaving) return undefined;
    // The browser can keep the page for "Back". Then nobody could leave this dialog.
    function forget(): void {
      flushSync(() => {
        setLeaving(false);
        setOpen(false);
      });
    }
    window.addEventListener("pagehide", forget);
    return () => {
      window.removeEventListener("pagehide", forget);
    };
  }, [isLeaving]);

  // The logout cannot be stopped.
  const close = () => {
    if (!isLeaving) setOpen(false);
  };
  return (
    <>
      <Button
        kind="quiet"
        size="small"
        onPress={() => {
          setOpen(true);
        }}
      >
        {text("setup.later")}
      </Button>
      <Dialog
        title={text("setup.stop_title")}
        isOpen={isOpen}
        onClose={close}
        // The link with the focus goes away.
        step={isLeaving ? "leaving" : "question"}
        actions={
          isLeaving ? (
            <Button kind="primary" busy>
              {text("setup.logging_out")}
            </Button>
          ) : (
            <>
              <ButtonLink
                kind="primary"
                href={LOGOUT_PATH}
                onPress={({ ctrlKey, metaKey, shiftKey }) => {
                  // Else another tab opens, and this one stays.
                  setLeaving(!ctrlKey && !metaKey && !shiftKey);
                }}
              >
                {text("action.log_out")}
              </ButtonLink>
              <Button onPress={close}>{text("action.stay_here")}</Button>
            </>
          )
        }
      >
        <p>{text("setup.stop_text")}</p>
        <p>{text(NEXT[part as SetupPart] ?? "setup.stop_goes_on")}</p>
      </Dialog>
    </>
  );
}
