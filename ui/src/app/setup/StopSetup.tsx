import { type ReactElement, useEffect, useEffectEvent, useState } from "react";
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

/** A download in place of the logout, or the stop button of the browser: no event tells the page. */
const WAY_BACK_MS = 10_000;

export interface StopSetupProps {
  part: string;
  /**
   * The logout starts, or the person is back. "isLate": the logout did not come in time. It can still have
   * ended the login, so the page must ask who the user is.
   */
  onLeaving: (isLeaving: boolean, isLate?: boolean) => void;
}

/** "Stop and continue later" says what the logout does, before it happens. */
export function StopSetup({ part, onLeaving }: StopSetupProps): ReactElement {
  const text = useText();
  const [isOpen, setOpen] = useState(false);
  const [isLeaving, setLeaving] = useState(false);

  const leave = (isNow: boolean, isLate = false) => {
    setLeaving(isNow);
    onLeaving(isNow, isLate);
  };
  const comeBack = useEffectEvent((isLate: boolean) => {
    leave(false, isLate);
  });

  useEffect(() => {
    if (!isLeaving) return undefined;
    // The question comes again, so the person can stay or try again.
    const wayBack = window.setTimeout(() => {
      comeBack(true);
    }, WAY_BACK_MS);
    // The browser can keep the page for "Back". Then nobody could leave this dialog.
    function forget(): void {
      flushSync(() => {
        comeBack(false);
        setOpen(false);
      });
    }
    window.addEventListener("pagehide", forget);
    return () => {
      window.clearTimeout(wayBack);
      window.removeEventListener("pagehide", forget);
    };
  }, [isLeaving]);

  // The page cannot stop the logout.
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
                onPress={({ altKey, ctrlKey, metaKey, shiftKey }) => {
                  // With a key, the browser opens another tab or saves a file, and this page stays.
                  leave(!altKey && !ctrlKey && !metaKey && !shiftKey);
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
