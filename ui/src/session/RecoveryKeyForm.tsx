import {
  type ReactElement,
  type ReactNode,
  useEffect,
  useRef,
  useState,
} from "react";
import { classes } from "../design/classes";
import { Button } from "../design/primitives/Button";
import { type TextFunction, useText } from "../i18n/useText";
import { type RecoveryKeyUse, sendRecoveryKey } from "./recoveryKey";
import {
  GROUP_SIZE,
  GROUPS,
  type KeyFields,
  RecoveryKeyInput,
} from "./RecoveryKeyInput";
import { withoutGaps } from "./unlockSecret";
import { useKeyScan } from "./useKeyScan";
import type { CheckStarter, VaultCodeProblem } from "./vaultCode";
import styles from "./VaultCodeForm.module.css";

export interface RecoveryKeyFormProps {
  use: RecoveryKeyUse;
  /** As in VaultCodeForm: without them the button stands outside of the form and names "formId". */
  submitLabel?: string;
  busyLabel?: string;
  formId?: string;
  /** "step": the button stands in a bar below the content, as in the set-up. */
  look?: "plain" | "step";
  /** Starts the check on the server. It gets the kind and never the key. */
  startCheck: CheckStarter;
  /** The person sends the text. "onPassed" or "onStopped" is the end. */
  onSubmit?: () => void;
  onPassed: () => void;
  onStopped: (problem: VaultCodeProblem) => void;
  /** The sentence for what a call threw. Null: the page shows it itself. */
  faultText: (fault: unknown) => string | null;
  /** The page still works on the answer, so nobody can send a key. */
  isBlocked: boolean;
  /** Stands beside the button. */
  children?: ReactNode;
}

interface Stop {
  problem: VaultCodeProblem;
  /** The fields with a mistake. The first field is 0. */
  wrongFields: readonly number[];
}

/** The sentences of part 08, section 5. None of them holds a part of the key. */
function problemText(
  text: TextFunction,
  problem: VaultCodeProblem,
  faultText: (fault: unknown) => string | null,
): string | null {
  switch (problem.mistake) {
    case "EMPTY":
      return text("recovery_key.empty");
    case "WRONG_CHARACTER":
      return problem.group === GROUPS
        ? text("recovery_key.wrong_check_group")
        : text("vault_code.wrong_character", { group: problem.group });
    case "NO_CHECK_GROUP":
      return text("vault_code.no_check_group");
    case "TOO_SHORT":
      return text("recovery_key.too_short", { count: problem.characters });
    case "TOO_LONG":
      return text("recovery_key.too_long", { count: problem.characters });
    case "WRONG_CHECK_GROUP":
      return text("recovery_key.mistake");
    case "OTHER_KIND":
      return text("recovery_key.is_vault_code");
    case "FAULT":
      return faultText(problem.fault);
  }
}

function wrongFieldsOf(
  problem: VaultCodeProblem,
  groups: readonly string[],
): number[] {
  const all = groups.map((_, field) => field);
  switch (problem.mistake) {
    case "WRONG_CHARACTER":
      return [problem.group - 1];
    case "NO_CHECK_GROUP":
    case "TOO_SHORT":
      return all.filter(
        (field) => withoutGaps(groups[field] ?? "").length < GROUP_SIZE,
      );
    case "FAULT":
      return [];
    default:
      return all;
  }
}

/**
 * Takes the key on the paper. After a mistake that the browser finds, the text stays: the person compares
 * each group with the paper. It goes away as soon as the check starts. A vault code goes away at once: it is
 * not on this paper, and it opens the vault.
 */
export function RecoveryKeyForm({
  use,
  submitLabel,
  busyLabel,
  formId,
  look = "plain",
  startCheck,
  onSubmit,
  onPassed,
  onStopped,
  faultText,
  isBlocked,
  children,
}: RecoveryKeyFormProps): ReactElement {
  const text = useText();
  const fields = useRef<KeyFields>(null);
  const [isBusy, setBusy] = useState(false);
  const [stop, setStop] = useState<Stop | null>(null);
  const isOff = isBusy || isBlocked;
  const scan = useKeyScan(
    text(use === "TEST" ? "recovery_key.scan_long" : "recovery_key.scan"),
    (groups) => {
      setStop(null);
      fields.current?.put(groups);
    },
  );
  // Else a new picture could change the key while its check runs.
  const scanButton = !isOff && scan.button;

  // The fields were off during the check, so the browser took their focus away.
  useEffect(() => {
    if (stop !== null) fields.current?.focus(stop.wrongFields[0] ?? 0);
  }, [stop]);

  async function check(groups: string[]): Promise<void> {
    const { problem } = await sendRecoveryKey(groups, use, (kind) => {
      fields.current?.empty();
      return startCheck(kind);
    });
    if (problem?.mistake === "OTHER_KIND") fields.current?.empty();
    setBusy(false);
    if (problem === null) {
      onPassed();
      return;
    }
    setStop({ problem, wrongFields: wrongFieldsOf(problem, groups) });
    onStopped(problem);
  }

  return (
    <form
      className={classes(styles["form"], look === "step" && styles["step"])}
      {...(formId === undefined ? {} : { id: formId })}
      method="post"
      noValidate
      onSubmit={(event) => {
        event.preventDefault();
        if (isOff) return;
        scan.end();
        setBusy(true);
        setStop(null);
        onSubmit?.();
        void check(fields.current?.read() ?? []);
      }}
    >
      <div className={styles["fields"]}>
        <RecoveryKeyInput
          ref={fields}
          error={
            stop === null
              ? undefined
              : (problemText(text, stop.problem, faultText) ?? undefined)
          }
          wrongFields={stop?.wrongFields ?? []}
          disabled={isOff}
          onEdit={() => {
            setStop(null);
            scan.forget();
          }}
        />
        {!isOff && scan.view}
        {submitLabel === undefined && scanButton}
      </div>
      {submitLabel !== undefined && (
        <div className={styles["actions"]}>
          <Button kind="primary" type="submit" busy={isOff}>
            {isOff ? (busyLabel ?? submitLabel) : submitLabel}
          </Button>
          {scanButton}
          {children}
        </div>
      )}
    </form>
  );
}
