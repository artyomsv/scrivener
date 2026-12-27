import {
  type ReactElement,
  type Ref,
  useId,
  useImperativeHandle,
  useRef,
} from "react";
import { GroupField } from "../design/primitives/GroupField";
import { useField } from "../design/primitives/useField";
import { useText } from "../i18n/useText";
import styles from "./RecoveryKeyInput.module.css";
import { groupsOf, withoutGaps } from "./unlockSecret";

export const GROUPS = 9;
export const GROUP_SIZE = 4;
/** A key without its check group. A text of this length begins in the first field. */
const FULL_KEY = 32;

/** The fields as the form sees them. */
export interface KeyFields {
  /** The text of each field, for the check only. */
  read: () => string[];
  empty: () => void;
  /** The groups from a QR code. They take the place of each typed text. */
  put: (groups: readonly string[]) => void;
  /** The first field is 0. */
  focus: (field: number) => void;
}

export interface RecoveryKeyInputProps {
  ref: Ref<KeyFields>;
  /** Why the key did not pass. */
  error?: string | undefined;
  /** The fields with a mistake. The first field is 0. */
  wrongFields: readonly number[];
  disabled: boolean;
  /** The person changed the text. */
  onEdit: () => void;
}

function fieldsOf(box: HTMLElement | null): HTMLInputElement[] {
  return [...(box?.querySelectorAll("input") ?? [])];
}

/** Takes the dashes and spaces out. The cursor stays between the same two characters. */
function clean(input: HTMLInputElement): void {
  const { value, selectionStart } = input;
  const text = withoutGaps(value);
  if (text === value) return;
  const place = withoutGaps(value.slice(0, selectionStart ?? undefined)).length;
  input.value = text;
  // Safari would give the focus back to a field that the person has left.
  if (document.activeElement === input) input.setSelectionRange(place, place);
}

/**
 * The 9 fields for the key from the paper (part 08, page P02). As in the form for the vault code, no text
 * of a field is in the state of React. The app fills a field only with a pasted text or with a QR code that
 * the person holds in front of the camera.
 */
export function RecoveryKeyInput({
  ref,
  error,
  wrongFields,
  disabled,
  onEdit,
}: RecoveryKeyInputProps): ReactElement {
  const text = useText();
  const id = useId();
  const box = useRef<HTMLDivElement>(null);
  const { aria, help } = useField({
    hint: text("recovery_key.type_help"),
    error,
  });

  useImperativeHandle(
    ref,
    () => ({
      read: () => fieldsOf(box.current).map(({ value }) => value),
      empty: () => {
        for (const field of fieldsOf(box.current)) field.value = "";
      },
      put: (groups) => {
        const all = fieldsOf(box.current);
        all.forEach((field, index) => {
          field.value = groups[index] ?? "";
        });
        // As after a paste: Enter sends the key.
        all.at(-1)?.focus();
      },
      focus: (field) => {
        fieldsOf(box.current)[field]?.focus();
      },
    }),
    [],
  );

  function paste(field: number, pasted: string): void {
    const all = fieldsOf(box.current);
    const isFull = groupsOf(pasted, 1).join("").length >= FULL_KEY;
    const start = isFull ? 0 : field;
    const groups = groupsOf(pasted, GROUPS - start);
    if (groups.length === 0) return;
    onEdit();
    groups.forEach((group, index) => {
      const target = all[start + index];
      if (target !== undefined) target.value = group;
    });
    const isLastWhole = (groups.at(-1)?.length ?? 0) >= GROUP_SIZE;
    const next = start + groups.length - (isLastWhole ? 0 : 1);
    all[Math.min(next, GROUPS - 1)]?.focus();
  }

  function type(
    field: number,
    input: HTMLInputElement,
    isComposing: boolean,
  ): void {
    onEdit();
    // A phone keyboard that still builds a word would lose it.
    if (!isComposing) clean(input);
    // Not after a change in the middle of the group.
    const isAtEnd = input.selectionStart === GROUP_SIZE;
    if (withoutGaps(input.value).length === GROUP_SIZE && isAtEnd)
      fieldsOf(box.current)[field + 1]?.focus();
  }

  return (
    <div role="group" aria-label={text("recovery_key.name")}>
      <div ref={box} className={styles["groups"]}>
        {Array.from({ length: GROUPS }, (_, field) => {
          const number = field + 1;
          const isLast = number === GROUPS;
          const isWrong = wrongFields.includes(field);
          return (
            <GroupField
              key={field}
              id={`${id}${String(number)}`}
              label={
                isLast
                  ? text("recovery_key.last_group")
                  : text("recovery_key.group", { number })
              }
              name={
                isLast
                  ? text("recovery_key.last_group_of", { count: GROUPS })
                  : text("recovery_key.group_of", { number, count: GROUPS })
              }
              maxLength={GROUP_SIZE}
              isInvalid={isWrong}
              disabled={disabled}
              // Not at each field: a screen reader would read the same sentence 9 times.
              describedBy={
                field === 0 || isWrong ? aria["aria-describedby"] : undefined
              }
              onInput={(event) => {
                const { isComposing } = event.nativeEvent;
                type(field, event.currentTarget, isComposing);
              }}
              onCompositionEnd={(event) => {
                clean(event.currentTarget);
              }}
              onPaste={(event) => {
                event.preventDefault();
                paste(field, event.clipboardData.getData("text"));
              }}
              onKeyDown={(event) => {
                if (event.key !== "Backspace" || field === 0) return;
                if (event.currentTarget.value !== "") return;
                // Else the key would also delete a character in the field before.
                event.preventDefault();
                fieldsOf(box.current)[field - 1]?.focus();
              }}
            />
          );
        })}
      </div>
      {help}
    </div>
  );
}
