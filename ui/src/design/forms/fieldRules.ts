// The checks of the browser (part 08, section 16). The server is still the judge.

/** The value of a field as its component gives it. A number or an amount is still text. */
export type FieldValue = string | boolean | null | readonly string[];

/** The values of a form, with the names that the server knows. */
export type FormValues<Values> = { [Name in keyof Values]: FieldValue };

/** The field codes of README 11.1. */
export type FieldCode =
  | "required"
  | "too_long"
  | "too_large"
  | "too_small"
  | "wrong_format"
  | "not_allowed";

export interface FieldRules<Value, Values> {
  label: string;
  /** The language of the label, if it is not the one of the page. */
  labelLang?: string | undefined;
  required?: boolean;
  /** Characters of a text (L23). */
  maxLength?: number;
  /** The text is a number between these limits. */
  range?: { min?: number; max?: number };
  /** Each other rule, for example a format. It is not asked for an empty field. */
  check?: (value: Value, values: Values) => FieldCode | undefined;
}

export type FormRules<Values> = {
  [Name in keyof Values]: FieldRules<Values[Name], Values>;
};

const NUMBER = /^-?\d+(?:\.\d+)?$/;

function isEmpty(value: FieldValue): boolean {
  if (typeof value === "string") return value.trim() === "";
  if (value === null || value === false) return true;
  return value !== true && value.length === 0;
}

function rangeCode(
  text: string,
  { min = -Infinity, max = Infinity }: { min?: number; max?: number },
): FieldCode | undefined {
  if (!NUMBER.test(text.trim())) return "wrong_format";
  const number = Number(text);
  if (number < min) return "too_small";
  return number > max ? "too_large" : undefined;
}

/** What is wrong with one field. Undefined: nothing. */
export function checkField<Values extends FormValues<Values>>(
  name: keyof Values,
  values: Values,
  rules: FormRules<Values>,
): FieldCode | undefined {
  const value = values[name];
  const { required = false, maxLength, range, check } = rules[name];
  if (isEmpty(value)) return required ? "required" : undefined;
  if (typeof value === "string") {
    if (maxLength !== undefined && value.length > maxLength) return "too_long";
    const code = range === undefined ? undefined : rangeCode(value, range);
    if (code !== undefined) return code;
  }
  return check?.(value, values);
}

export function fieldNames<Values>(
  rules: FormRules<Values>,
): (keyof Values & string)[] {
  return Object.keys(rules) as (keyof Values & string)[];
}

function isSame(one: FieldValue, other: FieldValue): boolean {
  if (one === null || other === null) return one === other;
  if (typeof one !== "object" || typeof other !== "object") {
    return one === other;
  }
  // A list of chosen values has no order.
  return (
    one.length === other.length && one.every((each) => other.includes(each))
  );
}

/** True if a person would lose input. A change that was taken back is none. */
export function isUnsaved<Values extends FormValues<Values>>(
  values: Values,
  saved: Values,
  rules: FormRules<Values>,
): boolean {
  return fieldNames(rules).some((name) => !isSame(values[name], saved[name]));
}
