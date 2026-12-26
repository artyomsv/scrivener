import type { ReactElement } from "react";
import { useText } from "../i18n/useText";
import { lockCallEnd } from "./lockedPage";
import { startUnlockCheck } from "./startCheck";
import { type SecretKind, VaultCodeForm } from "./VaultCodeForm";

export interface UnlockFormProps {
  /** "appName" of GET /api/public-config. */
  appName: string;
  /** The field has the focus when the page starts. */
  isPageStart: boolean;
  /** The button stands outside of the form and names this ID, as in the footer of a dialog. */
  formId?: string;
  /** The code has the right form, and the first request goes out. */
  onStarted: () => void;
  onOpened: () => void;
  /** What a call threw. Null: the browser found a mistake, and the form shows it. */
  onStopped: (fault: unknown) => void;
}

function startCheck(methodKind: SecretKind) {
  return startUnlockCheck({ purpose: "UNLOCK", methodKind });
}

/** Opens the vault with the vault code. A recovery key in the same field works too. */
export function UnlockForm({
  appName,
  isPageStart,
  formId,
  onStarted,
  onOpened,
  onStopped,
}: UnlockFormProps): ReactElement {
  const text = useText();
  return (
    <VaultCodeForm
      use="UNLOCK"
      appName={appName}
      isPageStart={isPageStart}
      {...(formId === undefined
        ? {
            submitLabel: text("action.unlock"),
            busyLabel: text("unlock.busy"),
            submitIcon: "key" as const,
          }
        : { formId })}
      startCheck={async (kind) => {
        onStarted();
        await lockCallEnd();
        return startCheck(kind);
      }}
      onPassed={onOpened}
      // The page shows it above the form.
      faultText={() => null}
      onStopped={(problem) => {
        onStopped(problem.mistake === "FAULT" ? problem.fault : null);
      }}
    />
  );
}
