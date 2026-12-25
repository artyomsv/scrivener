import { type ReactElement, useEffect, useId, useRef } from "react";
import { errorText, fieldErrorText } from "../../i18n/codeText";
import { useText } from "../../i18n/useText";
import { Disclosure } from "../primitives/Disclosure";
import { Icon } from "../primitives/Icon";
import { Link } from "../primitives/Link";
import styles from "./FormSummary.module.css";
import type { Summary, SummaryEntry } from "./useRecordForm";

/** A group of radio buttons cannot have the focus itself. Its chosen button gets it, or the first. */
function focusField(id: string): void {
  const field = document.getElementById(id);
  const inner =
    field?.querySelector<HTMLElement>("input:enabled:checked") ??
    field?.querySelector<HTMLElement>("input:enabled");
  (inner ?? field)?.focus();
}

function Entry({
  label,
  labelLang,
  fieldId,
  code,
}: SummaryEntry): ReactElement {
  const text = useText();
  return (
    <li>
      <span lang={labelLang}>
        {fieldId === undefined ? (
          label
        ) : (
          <Link
            href={`#${fieldId}`}
            onFollow={() => {
              focusField(fieldId);
            }}
          >
            {label}
          </Link>
        )}
      </span>
      {": "}
      {fieldErrorText(text, code)}
    </li>
  );
}

/** Says why the submit was refused. It gets the focus after each refused submit. */
export function FormSummary({
  summary,
}: {
  summary: Summary | null;
}): ReactElement | null {
  const text = useText();
  const titleId = useId();
  const ref = useRef<HTMLDivElement>(null);
  const attempt = summary?.attempt;
  useEffect(() => {
    if (attempt !== undefined) ref.current?.focus();
  }, [attempt]);
  if (summary === null) return null;

  const { fault, entries } = summary;
  const { sentence, details } = errorText(text, fault);
  const hasMarked = entries.some(({ fieldId }) => fieldId !== undefined);
  return (
    <div
      ref={ref}
      role="group"
      tabIndex={-1}
      aria-labelledby={titleId}
      className={styles["summary"]}
    >
      <Icon name="cross" />
      <div className={styles["content"]}>
        <p id={titleId} className={styles["title"]}>
          {fault.code === "invalid_field" && !hasMarked
            ? text("form.entry_refused")
            : sentence}
        </p>
        {entries.length > 0 && (
          <ul>
            {entries.map((entry) => (
              <Entry key={`${entry.label} ${entry.code}`} {...entry} />
            ))}
          </ul>
        )}
        {entries.length === 0 && details !== null && (
          <Disclosure title={text("notice.details")}>
            <p className={styles["details"]}>{details}</p>
          </Disclosure>
        )}
      </div>
    </div>
  );
}
