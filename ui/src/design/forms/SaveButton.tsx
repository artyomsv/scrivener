import type { ReactElement } from "react";
import { useText } from "../../i18n/useText";
import { Button } from "../primitives/Button";
import type { FormState } from "./useRecordForm";

export interface SaveButtonProps {
  form: Pick<FormState, "id" | "isSaving">;
  /** Other words than "Save". */
  children?: string;
}

/**
 * Submits its form, also from the foot of a SidePanel. It stands outside the fieldset of the form, so
 * it keeps the focus while the form is saved.
 */
export function SaveButton({ form, children }: SaveButtonProps): ReactElement {
  const text = useText();
  return (
    <Button kind="primary" type="submit" form={form.id} busy={form.isSaving}>
      {form.isSaving
        ? text("action.saving")
        : (children ?? text("action.save"))}
    </Button>
  );
}
