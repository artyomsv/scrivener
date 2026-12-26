import { type ReactElement, useState } from "react";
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
  onWay: (way: SecretKind) => void;
  /** "appName" of GET /api/public-config. */
  appName: string;
  /** The field has the focus when the page starts. */
  isPageStart: boolean;
  /** The code has the right form, and the first request goes out. */
  onStarted: () => void;
  onOpened: () => void;
  /** What a call threw. Null: the browser found a mistake, and the form shows it. */
  onStopped: (fault: unknown) => void;
}

/** Opens the vault with the vault code or the recovery key. */
export function UnlockForm({
  way,
  onWay,
  appName,
  isPageStart,
  onStarted,
  onOpened,
  onStopped,
}: UnlockFormProps): ReactElement {
  const text = useText();
  const [isBusy, setBusy] = useState(false);
  const isCode = way === "VAULT_CODE";
  const form = {
    use: "UNLOCK" as const,
    busyLabel: text("unlock.busy"),
    startCheck: async (methodKind: SecretKind): Promise<StartedCheck> => {
      setBusy(true);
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
      onStopped(problem.mistake === "FAULT" ? problem.fault : null);
    },
  };
  // Else the check of one key could end while the person types the other one.
  const other = !isBusy && (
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
      submitLabel={text("action.unlock")}
      submitIcon="key"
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
