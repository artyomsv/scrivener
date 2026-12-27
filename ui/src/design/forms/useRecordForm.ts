import { useId, useLayoutEffect, useRef, useState } from "react";
import { fieldErrorText } from "../../i18n/codeText";
import { useText } from "../../i18n/useText";
import {
  checkField,
  fieldNames,
  type FormRules,
  type FormValues,
  isUnsaved,
} from "./fieldRules";
import { faultOf, type FormFault, isStopped, type Refusal } from "./refusal";
import { useAfterPress } from "./useAfterPress";
import { type Leaving, useLeaving, useNextTask } from "./useLeaving";

/** A record as the person sees it in the form. */
export interface FormRecord<Values> {
  values: Values;
  /** Undefined: the record is new, or it has no version. */
  version?: number | undefined;
}

export interface FormRequest<Values> {
  values: Values;
  version: number | undefined;
  /** For a call that creates a record. The same one until a call was successful. */
  idempotencyKey: string;
}

export interface RecordFormOptions<Values, Answer> {
  /** Read once, when the form opens. Another record needs another "key" of the component. */
  record: FormRecord<Values>;
  fields: FormRules<Values>;
  /** Sends the call. What it throws goes to the fields and to the summary. */
  save: (request: FormRequest<Values>) => Promise<Answer>;
  /** After the input counts as saved, so a jump to another page does not ask. */
  onSaved?: (answer: Answer) => void;
  /** For a form that stays open: the record in the answer, with its new version. */
  recordOf?: (answer: Answer) => FormRecord<Values>;
}

/** The props that each field of a form gets. */
export interface FieldFrame {
  id: string;
  label: string;
  labelLang: string | undefined;
  error: string | undefined;
  required: boolean;
  onBlur: () => void;
}

export interface FieldInput<Value> extends FieldFrame {
  value: Value;
  onChange: (value: Value) => void;
}

export interface SummaryEntry {
  label: string;
  labelLang: string | undefined;
  /** Undefined: the form has no field with this name. */
  fieldId: string | undefined;
  code: string;
}

export interface Summary extends Refusal {
  entries: readonly SummaryEntry[];
}

/** What RecordForm and SaveButton need. */
export interface FormState extends Leaving {
  id: string;
  isUnsaved: boolean;
  isSaving: boolean;
  /** Null: the last submit was not refused. */
  summary: Summary | null;
  submit: () => void;
}

export interface RecordFormState<Values> extends FormState {
  values: Values;
  change: <Name extends keyof Values & string>(
    name: Name,
    value: Values[Name],
  ) => void;
  /** For a field with "value", such as TextField or Select. */
  input: <Name extends keyof Values & string>(
    name: Name,
  ) => FieldInput<Values[Name]>;
  /** For a field with another property, such as "checked" of Checkbox. */
  frame: (name: keyof Values & string) => FieldFrame;
}

type Errors = ReadonlyMap<string, string>;

const NO_ERRORS: Errors = new Map();

function newKey(): string {
  return crypto.randomUUID();
}

function localFault<Values extends FormValues<Values>>(
  values: Values,
  rules: FormRules<Values>,
): FormFault | null {
  const fields = fieldNames(rules).flatMap((name) => {
    const code = checkField(name, values, rules);
    return code === undefined ? [] : [{ name, code }];
  });
  return fields.length === 0 ? null : { code: "invalid_field", fields };
}

function summaryOf<Values>(
  refusal: Refusal | null,
  rules: FormRules<Values>,
  fieldId: (name: string) => string,
): Summary | null {
  if (refusal === null) return null;
  const names = fieldNames(rules);
  const entries = (refusal.fault.fields ?? []).map(({ name, code }) => {
    const known = names.find((each) => each === name);
    return known === undefined
      ? { label: name, labelLang: undefined, fieldId: undefined, code }
      : {
          label: rules[known].label,
          labelLang: rules[known].labelLang,
          fieldId: fieldId(known),
          code,
        };
  });
  return { ...refusal, entries };
}

interface Input<Values> {
  values: Values;
  errors: Errors;
  /** Shows other values without an error. */
  show: (values: Values) => void;
  change: RecordFormState<Values>["change"];
  /** The check when a person leaves a field. */
  check: (name: keyof Values & string) => void;
  refuse: (fault: FormFault) => void;
}

function useInput<Values extends FormValues<Values>>(
  start: Values,
  rules: FormRules<Values>,
): Input<Values> {
  const [values, setValues] = useState(start);
  const [errors, setErrors] = useState(NO_ERRORS);
  // A check can come later than the event that asked for it.
  const latest = useRef(values);
  useLayoutEffect(() => {
    latest.current = values;
  }, [values]);
  return {
    values,
    errors,
    show: (next) => {
      setValues(next);
      setErrors(NO_ERRORS);
    },
    change: (name, value) => {
      setValues((old) => ({ ...old, [name]: value }));
      // The error was about the old value. The next check comes when the person leaves the field.
      setErrors((old) => new Map([...old].filter(([wrong]) => wrong !== name)));
    },
    check: (name) => {
      const code = checkField(name, latest.current, rules);
      // Without a code, an error of the server stays: it is about this same value.
      if (code !== undefined) setErrors((old) => new Map(old).set(name, code));
    },
    refuse: ({ fields = [] }) => {
      setErrors(new Map(fields.map(({ name, code }) => [name, code])));
    },
  };
}

/** Does the same for each form (part 08, section 16). Nothing of it is stored in the browser. */
export function useRecordForm<Values extends FormValues<Values>, Answer>({
  record: start,
  fields: rules,
  save,
  onSaved,
  recordOf,
}: RecordFormOptions<Values, Answer>): RecordFormState<Values> {
  const text = useText();
  const id = useId();
  const [record, setRecord] = useState(start);
  const [idempotencyKey, setKey] = useState(newKey);
  const [refusal, setRefusal] = useState<Refusal | null>(null);
  const [isSaving, setSaving] = useState(false);
  const runNext = useNextTask();
  const afterPress = useAfterPress();
  const { values, errors, show, change, check, refuse } = useInput(
    start.values,
    rules,
  );
  const unsaved = isUnsaved(values, record.values, rules);
  const leaving = useLeaving({
    isUnsaved: unsaved,
    isSaving,
    drop: () => {
      show(record.values);
    },
  });

  function refuseAll(fault: FormFault): void {
    refuse(fault);
    setRefusal((old) => ({ attempt: (old?.attempt ?? 0) + 1, fault }));
  }

  function succeed(answer: Answer): void {
    const next = recordOf?.(answer) ?? { ...record, values };
    setRecord(next);
    show(next.values);
    setRefusal(null);
    setKey(newKey());
    setSaving(false);
    const goOn = leaving.onSaved();
    runNext(() => {
      onSaved?.(answer);
      goOn?.();
    });
  }

  function submit(): void {
    if (isSaving) return;
    const fault = localFault(values, rules);
    if (fault !== null) {
      refuseAll(fault);
      return;
    }
    setSaving(true);
    // Inside a promise, so an error of "save" before its call does not leave the form locked.
    new Promise<Answer>((resolve) => {
      resolve(save({ values, version: record.version, idempotencyKey }));
    })
      .then(succeed)
      .catch((error: unknown) => {
        setSaving(false);
        leaving.onRefused();
        if (!isStopped(error)) refuseAll(faultOf(error));
      });
  }

  const fieldId = (name: string): string => `${id}-${name}`;

  function frame(name: keyof Values & string): FieldFrame {
    const { label, labelLang, required = false } = rules[name];
    const code = errors.get(name);
    return {
      id: fieldId(name),
      label,
      labelLang,
      error: code === undefined ? undefined : fieldErrorText(text, code),
      required,
      onBlur: () => {
        // The lock of the form can take the focus out of a field.
        if (isSaving) return;
        afterPress(() => {
          check(name);
        });
      },
    };
  }

  return {
    leave: leaving.leave,
    question: leaving.question,
    isWaiting: leaving.isWaiting,
    id,
    isUnsaved: unsaved,
    isSaving,
    summary: summaryOf(refusal, rules, fieldId),
    submit,
    values,
    change,
    frame,
    input: (name) => ({
      ...frame(name),
      value: values[name],
      onChange: (value) => {
        change(name, value);
      },
    }),
  };
}
