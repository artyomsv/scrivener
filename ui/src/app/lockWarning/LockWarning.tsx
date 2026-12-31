import { type ReactElement, type ReactNode, use, useLayoutEffect } from "react";
import {
  endText,
  isIdleEnd,
  isLoginEnd,
  type VaultTimes,
} from "../../design/domain/vaultEnd";
import { PageExitContext } from "../../design/forms/pageExit";
import { AlertDialog } from "../../design/primitives/AlertDialog";
import { Button } from "../../design/primitives/Button";
import { NoticeBar } from "../../design/primitives/NoticeBar";
import { formatClock } from "../../i18n/format";
import { useText } from "../../i18n/useText";
import type { UnlockFormState } from "../unlock/unlockAgainProps";
import { pauseActivity } from "../watchActivity";
import { MinuteVoice } from "./MinuteVoice";
import type { StayOpen } from "./useStayOpen";

/** "Unlock again now", from the press on. */
export type UnlockStep =
  | { state: "NONE" | "LOADING" | "MISSING" }
  | { state: "FORM"; form: UnlockFormState };

export interface LockWarningProps {
  /** Undefined: the vault is not open. */
  times: VaultTimes | undefined;
  isOpen: boolean;
  stay: StayOpen;
  unlock: UnlockStep;
  onUnlock: () => void;
  onLock: () => void;
  onClose: () => void;
  /** The ID of the form for the vault code, and the form. */
  formId: string;
  form: ReactNode;
}

function Fault({ stay, unlock }: LockWarningProps): ReactElement | null {
  const text = useText();
  const { fault } = stay;
  if (unlock.state === "MISSING") {
    return (
      <NoticeBar tone="danger" title={text("warning.no_form")}>
        {text("warning.no_form_help")}
      </NoticeBar>
    );
  }
  if (fault === undefined) return null;
  const name = fault.isSilent ? "stay_silent" : "stay_failed";
  return (
    <NoticeBar key={fault.number} tone="danger" title={text(`warning.${name}`)}>
      {text("warning.stay_help", { time: formatClock(fault.openUntil) })}
    </NoticeBar>
  );
}

/**
 * The button that makes the time longer. After the total time, only a new unlock does. At the end of the
 * login, nothing does.
 */
function MoreTime(
  props: LockWarningProps & { kind: "idle" | "total" | "login" },
): ReactElement | null {
  const text = useText();
  const { kind, stay, unlock, onUnlock, formId } = props;
  if (unlock.state === "FORM") {
    const { form } = unlock;
    if (form === "OFF") return null;
    const isBusy = form === "BUSY";
    return (
      <Button
        kind="primary"
        type="submit"
        form={formId}
        icon="key"
        busy={isBusy}
      >
        {text(isBusy ? "warning.opening" : "action.unlock")}
      </Button>
    );
  }
  if (kind === "idle") {
    return (
      <Button kind="primary" busy={stay.isBusy} onPress={stay.start}>
        {text("action.stay_open")}
      </Button>
    );
  }
  if (kind === "login") return null;
  return (
    <Button kind="primary" busy={unlock.state === "LOADING"} onPress={onUnlock}>
      {text("action.unlock_again")}
    </Button>
  );
}

/**
 * D-LOCK-WARNING (part 08, section 14.1). While it is open, a key or a click in this tab is no action of
 * the user: else the key that closes it would make the time longer.
 */
export function LockWarning(props: LockWarningProps): ReactElement {
  const text = useText();
  const { times, isOpen, unlock, onLock, onClose, form } = props;
  useLayoutEffect(() => (isOpen ? pauseActivity() : undefined), [isOpen]);

  // Nobody can type below the dialog, so this does not change while it is open.
  const isUnsaved = use(PageExitContext)?.isHeld() === true;
  const isIdle = times !== undefined && isIdleEnd(times);
  const isForm = unlock.state === "FORM";
  const end = times !== undefined && isLoginEnd(times) ? "login" : "total";
  const kind = isIdle ? "idle" : end;
  const step = isForm ? "form" : kind;
  return (
    <AlertDialog
      aboveDialogs
      isOpen={isOpen}
      onClose={onClose}
      step={step === "login" ? "form" : step}
      title={text(`warning.${step}`)}
      actions={
        <>
          <MoreTime {...props} kind={kind} />
          <Button onPress={onLock}>{text("action.lock_now")}</Button>
        </>
      }
    >
      {times !== undefined && (
        <>
          <p>
            {isForm
              ? endText(text, times)
              : text(`warning.${kind}_help`, {
                  time: formatClock(times.idleEnd),
                  minutes: times.minutesLeft,
                })}
          </p>
          {isUnsaved && !isForm && <p>{text("warning.unsaved")}</p>}
          <MinuteVoice
            minutes={times.minutesLeft}
            words={endText(text, times)}
          />
        </>
      )}
      <Fault {...props} />
      {isForm && form}
    </AlertDialog>
  );
}
