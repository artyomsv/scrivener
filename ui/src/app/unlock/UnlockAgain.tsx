import { type ReactElement, useEffect, useRef } from "react";
import { holdPolling } from "../../api/changes";
import { NoticeBar } from "../../design/primitives/NoticeBar";
import { useText } from "../../i18n/useText";
import { UnlockForm } from "../../session/UnlockForm";
import styles from "./UnlockAgain.module.css";
import { isDamaged, noticeOf, secondsToWait } from "./unlockFault";
import { useUnlock } from "./useUnlock";

const MINUTE_SECONDS = 60;

/** "OFF": no other code can help now, so there is no field. */
export type UnlockFormState = "READY" | "BUSY" | "OFF";

export interface UnlockAgainProps {
  /** "appName" of GET /api/public-config. */
  appName: string;
  /** The button of the dialog names it. */
  formId: string;
  onState: (state: UnlockFormState) => void;
}

/**
 * Opens a new vault session while the page stays (part 08, section 14.1). It needs the texts "unlock". The
 * code is only in the field, so it goes away with the dialog.
 */
export function UnlockAgain({
  appName,
  formId,
  onState,
}: UnlockAgainProps): ReactElement {
  const text = useText();
  const notice = useRef<HTMLDivElement>(null);
  const goOn = useRef<() => void>(undefined);
  const { lastTry, start, opened, stopped } = useUnlock();
  const { number, fault, kind } = lastTry;
  const wait = secondsToWait(fault);
  const isOff = wait !== undefined || isDamaged(fault);

  // The field is gone, and the focus must not get lost.
  useEffect(() => {
    if (isOff) notice.current?.focus();
  }, [isOff]);

  const { title, help } =
    wait === undefined
      ? noticeOf(text, fault, kind)
      : {
          title: text("unlock.too_many"),
          help: text("unlock.too_many_help", {
            minutes: Math.max(1, Math.ceil(wait / MINUTE_SECONDS)),
          }),
        };
  return (
    <>
      {fault !== null && (
        <div ref={notice} tabIndex={-1} className={styles["notice"]}>
          {/* Each of them answers a press while the time runs, so all are read at once. */}
          <NoticeBar key={number} tone="danger" title={title}>
            {help}
          </NoticeBar>
        </div>
      )}
      {!isOff && (
        <UnlockForm
          // A recovery key in this field works too.
          way="VAULT_CODE"
          appName={appName}
          formId={formId}
          isPageStart={false}
          onStarted={() => {
            onState("BUSY");
            // A poll with the old cookie would say that the vault is locked, and the page would lose its input.
            goOn.current = holdPolling();
            start();
          }}
          // Both come also when the dialog is closed already: the call runs to its end.
          onOpened={() => {
            opened();
            goOn.current?.();
          }}
          onStopped={(next, sent) => {
            goOn.current?.();
            stopped(next, sent);
            const isOver = secondsToWait(next) !== undefined || isDamaged(next);
            onState(isOver ? "OFF" : "READY");
          }}
        />
      )}
    </>
  );
}
