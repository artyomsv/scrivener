import { type ReactElement, useEffect } from "react";
import type { FormFault } from "../../design/forms/refusal";
import { useAnnouncer } from "../../design/primitives/LiveRegions";
import { NoticeBar } from "../../design/primitives/NoticeBar";
import { errorText } from "../../i18n/codeText";
import { useText } from "../../i18n/useText";

export type Notice =
  /** The service does not know the list any more. It gives no reason, so the page names none. */
  | { kind: "over" }
  /** A new list must wait for the end of the part that runs. */
  | { kind: "still_runs" }
  | { kind: "not_started"; part: number; fault: FormFault }
  /** There is no list. It stands in the place of the page. */
  | { kind: "failed"; fault: FormFault };

export function ExportNotice({
  notice,
}: {
  notice: Notice | null;
}): ReactElement | null {
  const text = useText();
  const { announce } = useAnnouncer();
  const key =
    notice?.kind === "over" || notice?.kind === "still_runs"
      ? `export.${notice.kind}`
      : null;
  const spoken = key === null ? "" : `${text(key)} ${text(`${key}_help`)}`;
  // The notice bar itself reads out only a "danger".
  useEffect(() => {
    if (spoken !== "") announce(spoken);
  }, [announce, spoken]);

  if (key !== null) {
    return (
      <NoticeBar tone="warning" title={text(key)}>
        {text(`${key}_help`)}
      </NoticeBar>
    );
  }
  if (notice?.kind !== "not_started") return null;
  return (
    <NoticeBar
      tone="danger"
      title={text("export.not_started", { part: notice.part })}
    >
      {errorText(text, notice.fault).sentence}
    </NoticeBar>
  );
}
