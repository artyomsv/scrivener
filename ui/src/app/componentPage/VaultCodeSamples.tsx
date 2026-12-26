import { type ReactElement, type ReactNode, useRef, useState } from "react";
import { ApiFault } from "../../api/apiError";
import { Button } from "../../design/primitives/Button";
import { errorText } from "../../i18n/codeText";
import { useText } from "../../i18n/useText";
import {
  type CodeToSave,
  type SecretKind,
  VaultCodeForm,
} from "../../session/VaultCodeForm";
import { makeVaultCode } from "../../session/vaultCode";
import { Sample } from "./Sample";
import styles from "./FieldSamples.module.css";

// P02 uses the form to save, and no page has the other two uses yet (E10-19, E11-10). The check starts
// here without a server, and the unlock key goes the real way, so the browser test sees each request.

const APP_NAME = "TEST app";
const NO_WORK = (): void => undefined;
const CHECK = {
  checkId: "00000000-0000-4000-8000-000000000009",
  vaultId: "00000000-0000-4000-8000-000000000001",
};
/** V12 of part 01, section 21.2. The secret counts from 0, so nobody can use it. */
const TEST_CODE = "000G-40R4-0M30-E209-185G-R38E-1W81-24GK-FVAM";

function startCheck(): Promise<typeof CHECK> {
  return Promise.resolve(CHECK);
}

interface PartProps {
  title: string;
  passed: SecretKind | null;
  children: ReactNode;
}

function Part({ title, passed, children }: PartProps): ReactElement {
  return (
    <section aria-label={title}>
      <h3>{title}</h3>
      {children}
      <p>{`Passed with: ${passed ?? "nothing"}`}</p>
    </section>
  );
}

function useSample() {
  const text = useText();
  const [passed, setPassed] = useState<SecretKind | null>(null);
  return {
    passed,
    form: {
      appName: APP_NAME,
      startCheck,
      onPassed: setPassed,
      faultText: (fault: unknown): string =>
        errorText(
          text,
          fault instanceof ApiFault ? fault : { code: "internal_error" },
        ).sentence,
    },
  };
}

function UnlockSample(): ReactElement {
  const { passed, form } = useSample();
  return (
    <Part title="Form to unlock" passed={passed}>
      <VaultCodeForm
        {...form}
        use="UNLOCK"
        submitLabel="Unlock"
        busyLabel="Opening the vault..."
        submitIcon="key"
      >
        <Button kind="quiet" onPress={NO_WORK}>
          Use the recovery key
        </Button>
      </VaultCodeForm>
    </Part>
  );
}

function TestSample(): ReactElement {
  const { passed, form } = useSample();
  return (
    <Part title="Form to check a new code" passed={passed}>
      <VaultCodeForm
        {...form}
        use="TEST"
        submitLabel="Check the code"
        busyLabel="Checking the code..."
      />
    </Part>
  );
}

function SaveSample(): ReactElement {
  const { passed, form } = useSample();
  const code = useRef<CodeToSave>(null);

  function putCode(): void {
    code.current?.put(TEST_CODE);
  }

  /** Another one each time, as in the first run. */
  async function putNewCode(): Promise<void> {
    const made = await makeVaultCode();
    code.current?.put(made);
  }

  return (
    <Part title="Form to save a new code" passed={passed}>
      <VaultCodeForm
        {...form}
        use="SAVE"
        codeRef={code}
        submitLabel="I have saved the code"
        busyLabel="Saving..."
        onStopped={putCode}
      >
        <Button onPress={putCode}>Put the TEST code</Button>
        <Button
          onPress={() => {
            void putNewCode();
          }}
        >
          Put a new code
        </Button>
      </VaultCodeForm>
    </Part>
  );
}

/** The three uses of the form (part 08, section 5). */
export function VaultCodeSamples(): ReactElement {
  return (
    <Sample title="Vault code">
      <div className={styles["grid"]}>
        <UnlockSample />
        <TestSample />
        <SaveSample />
      </div>
    </Sample>
  );
}
