import { type ReactElement, useState } from "react";
import { ApiFault } from "../../api/apiError";
import { RecordForm } from "../../design/forms/RecordForm";
import { SaveButton } from "../../design/forms/SaveButton";
import {
  type FormRecord,
  type RecordFormState,
  useRecordForm,
} from "../../design/forms/useRecordForm";
import { Button } from "../../design/primitives/Button";
import { Checkbox } from "../../design/primitives/Checkbox";
import { RadioGroup } from "../../design/primitives/RadioGroup";
import { Select } from "../../design/primitives/Select";
import { TextArea } from "../../design/primitives/TextArea";
import { TextField } from "../../design/primitives/TextField";
import { useText } from "../../i18n/useText";
import styles from "./ComponentPage.module.css";
import fields from "./FieldSamples.module.css";
import { Sample } from "./Sample";
import { asOptions, PERSONS, YEARS } from "./sampleValues";

interface SampleValues {
  issuer: string;
  limit: string;
  year: string | null;
  person: string | null;
  note: string;
  agreed: boolean;
}

const NEW_RECORD: FormRecord<SampleValues> = {
  values: {
    issuer: "",
    limit: "",
    year: null,
    person: null,
    note: "",
    agreed: false,
  },
};
const NOTE_LENGTH = 20;

const REFUSED = new ApiFault(
  {
    status: 400,
    code: "invalid_field",
    fields: [
      { name: "issuer", code: "not_allowed" },
      { name: "TEST-unknown", code: "too_small" },
    ],
  },
  "POST",
);
const FAILED = new ApiFault(
  {
    status: 500,
    code: "internal_error",
    requestId: "00000000-0000-4000-8000-000000000000",
  },
  "POST",
);

/** The answer that the call waits for. */
interface Call {
  succeed: () => void;
  refuse: (fault: ApiFault) => void;
}

function Fields({
  form,
}: {
  form: RecordFormState<SampleValues>;
}): ReactElement {
  return (
    <div className={fields["grid"]}>
      <TextField {...form.input("issuer")} hint="The name on the paper." />
      <TextField {...form.input("limit")} hint="From 0 to 100" />
      <Select {...form.input("year")} options={asOptions(YEARS)} />
      <RadioGroup {...form.input("person")} options={asOptions(PERSONS)} />
      <TextArea {...form.input("note")} maxLength={NOTE_LENGTH} />
      <Checkbox
        {...form.frame("agreed")}
        checked={form.values.agreed}
        onChange={(agreed) => {
          form.change("agreed", agreed);
        }}
      />
    </div>
  );
}

/** A form with each way out. The buttons below it give the answer of the server. */
export function FormSamples(): ReactElement {
  const text = useText();
  const [keys, setKeys] = useState<readonly string[]>([]);
  const [call, setCall] = useState<Call | null>(null);
  const [left, setLeft] = useState(0);
  const form = useRecordForm({
    record: NEW_RECORD,
    fields: {
      issuer: { label: "Name of the issuer", required: true, maxLength: 200 },
      limit: { label: "Limit", range: { min: 0, max: 100 } },
      year: { label: "Year of issue", required: true },
      person: { label: "Person", required: true },
      note: { label: "Notiz", labelLang: "de", maxLength: NOTE_LENGTH },
      agreed: { label: "I have read this", required: true },
    },
    save: ({ idempotencyKey }) => {
      // From the last state: two calls of one click must count as two.
      setKeys((old) => [...old, idempotencyKey]);
      return new Promise<void>((succeed, refuse) => {
        setCall({ succeed, refuse });
      });
    },
  });
  return (
    <Sample title="Form of a record">
      <RecordForm
        form={form}
        actions={
          <>
            <SaveButton form={form} />
            <Button
              onPress={() => {
                form.leave(() => {
                  setLeft(left + 1);
                });
              }}
            >
              {text("action.cancel")}
            </Button>
          </>
        }
      >
        <Fields form={form} />
      </RecordForm>
      <div className={styles["row"]}>
        <Button
          size="small"
          onPress={() => {
            call?.succeed();
          }}
        >
          Server saves
        </Button>
        <Button
          size="small"
          onPress={() => {
            call?.refuse(REFUSED);
          }}
        >
          Server refuses
        </Button>
        <Button
          size="small"
          onPress={() => {
            call?.refuse(FAILED);
          }}
        >
          Server fails
        </Button>
      </div>
      <p>
        {`Calls: ${String(keys.length)}. Keys: ${String(new Set(keys).size)}. Unsaved: ${form.isUnsaved ? "yes" : "no"}. Left: ${String(left)}.`}
      </p>
    </Sample>
  );
}
