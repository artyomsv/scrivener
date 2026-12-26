import { type ReactElement, useRef, useState } from "react";
import { Button } from "../design/primitives/Button";
import { useText } from "../i18n/useText";
import { lockCallEnd } from "./lockedPage";
import { RecoveryKeyForm } from "./RecoveryKeyForm";
import { startUnlockCheck } from "./startCheck";
import type { StartedCheck, VaultCodeProblem } from "./vaultCode";
import { type SecretKind, VaultCodeForm } from "./VaultCodeForm";

export interface UnlockFormProps {
  /** The fields that the page shows. The other kind works in them too. */
  way: SecretKind;
  /** Without it, there is no button for the other fields. */
  onWay?: (way: SecretKind) => void;
  /** "appName" of GET /api/public-config. */
  appName: string;
  /** The field has the focus when the page starts. */
  isPageStart: boolean;
  /** Only for the vault code: the button stands outside of the form and names this ID, as in a dialog. */
  formId?: string;
  /** The code has the right form, and the first request goes out. */
  onStarted: () => void;
  onOpened: () => void;
  /**
   * What a call threw, and the kind of the key that it was about. Null: the browser found a mistake, and
   * the form shows it.
   */
  onStopped: (fault: unknown, kind: SecretKind) => void;
}

/** Opens the vault with the vault code or the recovery key. */
export function UnlockForm({
  way,
  onWay,
  appName,
  isPageStart,
  formId,
  onStarted,
  onOpened,
  onStopped,
}: UnlockFormProps): ReactElement {
  const text = useText();
  const [isBusy, setBusy] = useState(false);
  const kind = useRef(way);
  const isCode = way === "VAULT_CODE";
  const form = {
    use: "UNLOCK" as const,
    busyLabel: text("unlock.busy"),
    onSubmit: () => {
      kind.current = way;
      setBusy(true);
    },
    startCheck: async (methodKind: SecretKind): Promise<StartedCheck> => {
      kind.current = methodKind;
      onStarted();
      await lockCallEnd();
      return startUnlockCheck({ purpose: "UNLOCK", methodKind });
    },
    onPassed: () => {
      setBusy(false);
      onOpened();
    },
    // The page shows it above the form.
    faultText: () => null,
    onStopped: (problem: VaultCodeProblem) => {
      setBusy(false);
      onStopped(
        problem.mistake === "FAULT" ? problem.fault : null,
        kind.current,
      );
    },
  };
  // Else the check of one key could end while the person types the other one.
  const other = !isBusy && onWay !== undefined && (
    <Button
      kind="quiet"
      onPress={() => {
        onWay(isCode ? "RECOVERY_KEY" : "VAULT_CODE");
      }}
    >
      {text(isCode ? "fresh.use_key" : "unlock.use_code")}
    </Button>
  );
  return isCode ? (
    <VaultCodeForm
      appName={appName}
      isPageStart={isPageStart}
      {...(formId === undefined
        ? {
            submitLabel: text("action.unlock"),
            submitIcon: "key" as const,
          }
        : { formId })}
      {...form}
    >
      {other}
    </VaultCodeForm>
  ) : (
    <RecoveryKeyForm
      submitLabel={text("unlock.with_key")}
      isBlocked={false}
      {...form}
    >
      {other}
    </RecoveryKeyForm>
  );
}
