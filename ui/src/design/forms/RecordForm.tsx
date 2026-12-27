import { type ReactElement, type ReactNode, useEffect, useRef } from "react";
import { useText } from "../../i18n/useText";
import { FormSummary } from "./FormSummary";
import { LeaveQuestion } from "./LeaveQuestion";
import styles from "./RecordForm.module.css";
import type { FormState } from "./useRecordForm";

export interface RecordFormProps {
  form: FormState;
  /** The fields. They are off while the form is saved. */
  children: ReactNode;
  /** The buttons below the fields. In a SidePanel they are in its foot. */
  actions?: ReactNode;
}

/** The frame of each form with useRecordForm: summary, fields, buttons and the question at leaving. */
export function RecordForm({
  form,
  children,
  actions,
}: RecordFormProps): ReactElement {
  const text = useText();
  const { id, isSaving, summary, question, isWaiting, submit } = form;
  const before = useRef<Element | null>(null);

  // Enter in a field submits too. The field is then off, and the browser takes its focus away.
  useEffect(() => {
    if (isSaving || document.activeElement !== document.body) return;
    const last = before.current;
    before.current = null;
    if (last instanceof HTMLElement) last.focus();
  }, [isSaving]);

  return (
    <>
      <form
        id={id}
        className={styles["form"]}
        noValidate
        onSubmit={(event) => {
          event.preventDefault();
          before.current = document.activeElement;
          submit();
        }}
      >
        <FormSummary summary={summary} />
        <fieldset className={styles["fields"]} disabled={isSaving}>
          {children}
        </fieldset>
        {actions !== undefined && (
          <div className={styles["actions"]}>{actions}</div>
        )}
        <p aria-live="polite" className={styles["waiting"]}>
          {isWaiting ? text("form.saved_first") : ""}
        </p>
      </form>
      <LeaveQuestion {...question} />
    </>
  );
}
