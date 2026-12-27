import { useQueryClient } from "@tanstack/react-query";
import {
  type ReactElement,
  type Ref,
  useEffect,
  useImperativeHandle,
} from "react";
import type { MethodView } from "../../api/generated";
import { RecordForm } from "../../design/forms/RecordForm";
import { SaveButton } from "../../design/forms/SaveButton";
import type { Leaving } from "../../design/forms/useLeaving";
import { useRecordForm } from "../../design/forms/useRecordForm";
import { Button } from "../../design/primitives/Button";
import { TextField } from "../../design/primitives/TextField";
import { useText } from "../../i18n/useText";
import { renameKey } from "./keysQuery";

/** L23 of part 03: the longest name. */
const MAX_LENGTH = 200;

export interface NameForm extends Pick<Leaving, "leave"> {
  focus: () => void;
}

export interface KeyNameFormProps {
  /** For a page that shows another key: the form asks first when its text is not saved. */
  ref: Ref<NameForm>;
  method: MethodView;
  onSaved: () => void;
  onCancel: () => void;
}

/** A name has no version: the last change wins. A lock takes the form and its text away. */
export function KeyNameForm({
  ref,
  method,
  onSaved,
  onCancel,
}: KeyNameFormProps): ReactElement {
  const text = useText();
  const client = useQueryClient();
  const form = useRecordForm({
    record: { values: { label: method.label ?? "" } },
    fields: {
      label: {
        label: text("keys.name"),
        required: true,
        maxLength: MAX_LENGTH,
      },
    },
    save: ({ values }) => renameKey(client, method.id, values.label.trim()),
    onSaved,
  });
  const { leave } = form;
  const { id } = form.frame("label");
  useImperativeHandle(ref, () => ({
    leave,
    focus: () => {
      document.getElementById(id)?.focus();
    },
  }));
  useEffect(() => {
    document.getElementById(id)?.focus();
  }, [id]);

  return (
    <RecordForm
      form={form}
      actions={
        <>
          <SaveButton form={form} />
          <Button
            onPress={() => {
              leave(onCancel);
            }}
          >
            {text("action.cancel")}
          </Button>
        </>
      }
    >
      <TextField
        {...form.input("label")}
        hint={text("keys.name_help")}
        maxLength={MAX_LENGTH}
      />
    </RecordForm>
  );
}
