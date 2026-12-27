import { type ReactElement, useId, useRef, useState } from "react";
import { ApiFault } from "../../api/apiError";
import { Button } from "../../design/primitives/Button";
import { Dialog } from "../../design/primitives/Dialog";
import { NoticeBar } from "../../design/primitives/NoticeBar";
import { type TextFunction, useText } from "../../i18n/useText";
import { RecoveryKeyForm } from "../../session/RecoveryKeyForm";
import { startUnlockCheck } from "../../session/startCheck";
import { type SecretKind, VaultCodeForm } from "../../session/VaultCodeForm";
import type { StartedCheck, VaultCodeProblem } from "../../session/vaultCode";
import { isDamaged, noticeOf, secondsToWait } from "../unlock/unlockFault";
import styles from "./FreshCheckDialog.module.css";
import type { AskedQuestion } from "./useFreshCheck";

const MINUTE_SECONDS = 60;

/** With another key it would be the same, so the page decides. */
const FOR_THE_PAGE = new Set([
  "login_required",
  "vault_locked",
  "vault_setup_incomplete",
  "account_closing",
  "state_conflict",
  "key_change_running",
  "key_change_stopped",
]);

function isForThePage(fault: unknown): fault is Error {
  // An error of another kind: the vault was locked while the call ran.
  return (
    fault instanceof Error &&
    (!(fault instanceof ApiFault) || FOR_THE_PAGE.has(fault.code))
  );
}

function wordsOf(
  text: TextFunction,
  fault: unknown,
  kind: SecretKind,
): { title: string; help: string } {
  const seconds = secondsToWait(fault);
  if (seconds !== undefined) {
    const minutes = Math.max(1, Math.ceil(seconds / MINUTE_SECONDS));
    return {
      title: text("unlock.too_many"),
      help: `${text("unlock.too_many_help", { minutes })} ${text("fresh.not_affected")}`,
    };
  }
  const { title, help } = noticeOf(text, fault, kind);
  const isRefused = fault instanceof ApiFault && fault.code === "unlock_failed";
  if (!isRefused) return { title, help };
  const older =
    kind === "VAULT_CODE" ? "fresh.older_code" : "fresh.older_paper";
  return { title, help: `${text("fresh.nothing_done")} ${text(older)}` };
}

interface Stop {
  kind: SecretKind;
  number: number;
  /** Null: the browser found a mistake, and the form shows it. */
  fault: unknown;
}

interface OpenProps {
  appName: string;
  asked: AskedQuestion;
}

function OpenDialog({ appName, asked }: OpenProps): ReactElement {
  const text = useText();
  const formId = useId();
  const checkId = useRef("");
  /** Of the key that the person sent. The check group tells it, and not the field. */
  const kind = useRef<SecretKind>("VAULT_CODE");
  const [way, setWay] = useState<SecretKind>("VAULT_CODE");
  const [isBusy, setBusy] = useState(false);
  const [stop, setStop] = useState<Stop>({
    kind: "VAULT_CODE",
    number: 0,
    fault: null,
  });
  const { purpose, words, onlyCode = false, onCancel } = asked;
  const isCode = way === "VAULT_CODE";
  const isOff =
    secondsToWait(stop.fault) !== undefined || isDamaged(stop.fault);
  const isTooOld = asked.isAgain && stop.number === 0;

  async function startCheck(methodKind: SecretKind): Promise<StartedCheck> {
    kind.current = methodKind;
    setStop((last) => ({ ...last, fault: null }));
    const started = await startUnlockCheck({ purpose, methodKind });
    checkId.current = started.checkId;
    return started;
  }

  function onStopped(problem: VaultCodeProblem): void {
    setBusy(false);
    const fault = problem.mistake === "FAULT" ? problem.fault : null;
    if (isForThePage(fault)) asked.onFault(fault);
    else {
      setStop(({ number }) => ({
        kind: kind.current,
        number: number + 1,
        fault,
      }));
    }
  }

  const form = {
    formId,
    // The dialog shows it above the form.
    faultText: () => null,
    onSubmit: () => {
      kind.current = way;
      setBusy(true);
    },
    onPassed: () => {
      asked.onPassed(checkId.current);
    },
    onStopped,
  };
  const title = asked.isAgain ? "fresh.again" : "fresh.title";
  return (
    <Dialog
      title={text(isCode ? title : "fresh.type_key")}
      isOpen={asked.isOpen}
      onClose={onCancel}
      step={isOff ? "off" : way}
      focusField={!isCode && !isOff}
      actions={
        isOff ? (
          <Button kind="primary" onPress={onCancel}>
            {text("action.close")}
          </Button>
        ) : (
          <>
            <Button
              kind="primary"
              type="submit"
              form={formId}
              busy={isBusy}
              {...(isCode ? { icon: "key" as const } : {})}
            >
              {text(isBusy ? "fresh.busy" : "fresh.confirm")}
            </Button>
            {/* Else the check of the code could end while the person types the key. */}
            {isCode && !onlyCode && !isBusy && (
              <Button
                onPress={() => {
                  setStop({ kind: "RECOVERY_KEY", number: 0, fault: null });
                  setWay("RECOVERY_KEY");
                }}
              >
                {text("fresh.use_key")}
              </Button>
            )}
            <Button kind={isCode ? "quiet" : "secondary"} onPress={onCancel}>
              {text("action.cancel")}
            </Button>
          </>
        )
      }
    >
      <p>{words}</p>
      {isTooOld && isCode && (
        <NoticeBar tone="warning" title={text("fresh.too_old")}>
          {text("fresh.nothing_done")}
        </NoticeBar>
      )}
      {stop.fault !== null && (
        <NoticeBar
          key={stop.number}
          tone="danger"
          title={wordsOf(text, stop.fault, stop.kind).title}
        >
          {wordsOf(text, stop.fault, stop.kind).help}
        </NoticeBar>
      )}
      {!isOff && isCode && (
        <VaultCodeForm
          use={onlyCode ? "TEST" : "UNLOCK"}
          appName={appName}
          startCheck={startCheck}
          {...form}
        />
      )}
      {!isOff && !isCode && (
        <RecoveryKeyForm
          use="UNLOCK"
          isBlocked={false}
          startCheck={startCheck}
          {...form}
        />
      )}
      {!isOff && isCode && (
        <p className={styles["valid"]}>{text("fresh.valid")}</p>
      )}
    </Dialog>
  );
}

/**
 * D-FRESH-CHECK (part 08, section 14.2): the person confirms one action with the vault code or the recovery
 * key. A page has one, with "asked" of useFreshCheck. It needs the texts "unlock".
 */
export function FreshCheckDialog({
  appName,
  asked,
}: {
  /** "appName" of GET /api/public-config. */
  appName: string;
  asked: AskedQuestion | null;
}): ReactElement | null {
  if (asked === null) return null;
  // A new opening begins with an empty field and without the last fault.
  return <OpenDialog key={asked.number} appName={appName} asked={asked} />;
}
