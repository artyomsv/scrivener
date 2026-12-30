import {
  type ReactElement,
  type ReactNode,
  type Ref,
  useEffect,
  useImperativeHandle,
  useRef,
  useState,
} from "react";
import { classes } from "../design/classes";
import { Button } from "../design/primitives/Button";
import type { IconName } from "../design/primitives/Icon";
import { SecretField } from "../design/primitives/SecretField";
import { TextField } from "../design/primitives/TextField";
import { type TextFunction, useText } from "../i18n/useText";
import type { SecretKind } from "./unlockSecret";
import {
  sendVaultCode,
  type CheckStarter,
  VAULT_CODE_USES,
  type VaultCodeProblem,
  type VaultCodeResult,
  type VaultCodeUse,
  vaultUserName,
} from "./vaultCode";
import styles from "./VaultCodeForm.module.css";

export type { SecretKind } from "./unlockSecret";

/** Puts a new code into the form, without React. So the code is in no state and in no attribute. */
export interface CodeToSave {
  put: (code: string) => void;
}

interface CommonProps {
  /** "appName" of GET /api/public-config. */
  appName: string;
  /**
   * The words on the button, and the words while the check runs. Without them the button stands outside of the
   * form and names "formId", as in the footer of a dialog.
   */
  submitLabel?: string;
  busyLabel?: string;
  formId?: string;
  submitIcon?: IconName;
  /** Starts the check on the server. It gets the kind and never the code. */
  startCheck: CheckStarter;
  /** The person sends the text. "onPassed" or "onStopped" is the end. */
  onSubmit?: () => void;
  onPassed: (kind: SecretKind, answer: unknown) => void;
  /** The sentence for what a call threw, for example an ApiFault. Null: the page shows it itself. */
  faultText: (fault: unknown) => string | null;
  /** The field has the focus when the page starts (app/usePageStart). */
  isPageStart?: boolean;
  /** The page does something else now that ends this code, so nobody can send it. */
  isBlocked?: boolean;
  /** "step": the button stands in a bar below the content, as in the set-up. */
  look?: "plain" | "step";
  /** The code did not pass, and the field is empty. The form for saving needs its code again. */
  onStopped?: ((problem: VaultCodeProblem) => void) | undefined;
  /** Stands below the field and above the button. */
  below?: ReactNode;
  /** Stands beside the button. */
  children?: ReactNode;
}

/** Only the form for saving can be filled by the app: a test of an own text would prove nothing. */
type UseProps =
  | { use: Extract<VaultCodeUse, "SAVE">; codeRef: Ref<CodeToSave> }
  | { use: Exclude<VaultCodeUse, "SAVE">; codeRef?: undefined };

export type VaultCodeFormProps = CommonProps & UseProps;

interface TakenText {
  entered: string;
  /** The form for saving holds another text than the new code. */
  isForeign: boolean;
}

/**
 * The code that the app put into a field, as long as it stands there. "readonly" stops a person, but a
 * password app can still write an old code into the field. It is in no ref, because React keeps refs.
 */
const PUT_CODES = new WeakMap<HTMLInputElement, string>();

/** The sentences of part 08, section 5. None of them holds a part of the code. */
function problemText(
  text: TextFunction,
  problem: VaultCodeProblem,
  faultText: (fault: unknown) => string | null,
): string | null {
  switch (problem.mistake) {
    case "EMPTY":
      return text("vault_code.empty");
    case "WRONG_CHARACTER":
      return text("vault_code.wrong_character", { group: problem.group });
    case "NO_CHECK_GROUP":
      return text("vault_code.no_check_group");
    case "TOO_SHORT":
      return text("vault_code.too_short", { count: problem.characters });
    case "TOO_LONG":
      return text("vault_code.too_long", { count: problem.characters });
    case "WRONG_CHECK_GROUP":
      return text("vault_code.mistake");
    case "OTHER_KIND":
      return text("vault_code.is_recovery_key");
    case "FAULT":
      return faultText(problem.fault);
  }
}

/**
 * The form of part 01, section 8.1, which a password app can save and fill. The field is uncontrolled:
 * the submit reads it once and empties it, also after a mistake.
 */
export function VaultCodeForm({
  use,
  codeRef,
  appName,
  submitLabel,
  busyLabel,
  formId,
  submitIcon,
  startCheck,
  onSubmit,
  onPassed,
  faultText,
  isPageStart = false,
  isBlocked = false,
  look = "plain",
  onStopped,
  below,
  children,
}: VaultCodeFormProps): ReactElement {
  const text = useText();
  const field = useRef<HTMLInputElement>(null);
  const [isShown, setShown] = useState(false);
  const [isBusy, setBusy] = useState(false);
  const [problem, setProblem] = useState<VaultCodeProblem | null>(null);
  const rules = VAULT_CODE_USES[use];

  useImperativeHandle(
    codeRef,
    () => ({
      put: (code) => {
        if (field.current === null) return;
        field.current.value = code;
        PUT_CODES.set(field.current, code);
      },
    }),
    [],
  );

  // The field was off during the check, so the browser took its focus away.
  useEffect(() => {
    if (problem !== null) field.current?.focus();
  }, [problem]);

  async function check({ entered, isForeign }: TakenText): Promise<void> {
    const result: VaultCodeResult = isForeign
      ? { problem: { mistake: "WRONG_CHECK_GROUP" } }
      : await sendVaultCode(entered, use, startCheck);
    setBusy(false);
    setProblem(result.problem);
    if (result.problem === null) onPassed(result.kind, result.answer);
    else onStopped?.(result.problem);
  }

  /** Gives the text to the caller only, and leaves an empty field that shows no text. */
  function takeText(): TakenText {
    const input = field.current;
    if (input === null) return { entered: "", isForeign: false };
    input.type = "password";
    setShown(false);
    const entered = input.value;
    input.value = "";
    const isForeign =
      use === "SAVE" && entered !== "" && entered !== PUT_CODES.get(input);
    PUT_CODES.delete(input);
    return { entered, isForeign };
  }

  return (
    <form
      className={classes(styles["form"], look === "step" && styles["step"])}
      {...(formId === undefined ? {} : { id: formId })}
      method="post"
      noValidate
      onSubmit={(event) => {
        event.preventDefault();
        if (isBusy || isBlocked) return;
        setBusy(true);
        setProblem(null);
        onSubmit?.();
        void check(takeText());
      }}
    >
      <div className={styles["fields"]}>
        {use === "SAVE" && (
          <div className={styles["why"]}>
            <h3>{text("vault_code.for_app")}</h3>
            <p>{text("vault_code.same_code")}</p>
          </div>
        )}
        <TextField
          label={text("vault_code.user_name")}
          value={vaultUserName(appName)}
          onChange={() => undefined}
          readOnly
          isUserName
        />
        <SecretField
          label={text(rules.label)}
          hint={text(rules.help)}
          error={
            problem === null
              ? undefined
              : (problemText(text, problem, faultText) ?? undefined)
          }
          inputRef={field}
          autoComplete={rules.autoComplete}
          readOnly={use === "SAVE"}
          disabled={isBusy || isBlocked}
          isPageStart={isPageStart}
          // The sheet above the form shows the new code.
          hasButton={use !== "SAVE"}
          isShown={isShown}
          onShow={setShown}
          showLabel={text("vault_code.show")}
          hideLabel={text("vault_code.hide")}
          onEdit={() => {
            setProblem(null);
          }}
        />
        {below}
      </div>
      {submitLabel !== undefined && (
        <div className={styles["actions"]}>
          <Button
            kind="primary"
            type="submit"
            busy={isBusy}
            {...(submitIcon === undefined ? {} : { icon: submitIcon })}
          >
            {isBusy ? (busyLabel ?? submitLabel) : submitLabel}
          </Button>
          {children}
        </div>
      )}
    </form>
  );
}
