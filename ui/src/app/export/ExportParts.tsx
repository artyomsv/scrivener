import type { ReactElement } from "react";
import type { ExportPart } from "../../api/generated";
import { Button } from "../../design/primitives/Button";
import { Disclosure } from "../../design/primitives/Disclosure";
import { formatClock, formatFileSize } from "../../i18n/format";
import { type TextFunction, useText } from "../../i18n/useText";
import type { PreparedExport } from "../../session/preparedExport";
import { Inside, NotEncrypted, NotInside } from "./ExportFacts";
import type { Notice } from "./ExportNotice";
import styles from "./ExportPage.module.css";
import { type Parts, useParts } from "./useParts";

/** The name that the service gives the file. */
function fileNameOf(part: number): string {
  return `export-${String(part)}.zip`;
}

/** Part 1 has the lists too, and their size is not in the plan. */
function sizeText(text: TextFunction, bytes: number): string {
  return bytes === 0 ? text("export.only_lists") : formatFileSize(bytes);
}

function PartRow({
  part: { number, approxBytes },
  startedAt,
  isOnItsWay,
  parts: { asking, isPartRunning, load },
}: {
  part: ExportPart;
  startedAt: string | undefined;
  /** This page started it, and the service has not said yet that it has ended. */
  isOnItsWay: boolean;
  parts: Parts;
}): ReactElement {
  const text = useText();
  const runs = isPartRunning && isOnItsWay;
  const state =
    startedAt === undefined
      ? text("export.not_loaded")
      : text("export.started_at", { time: formatClock(startedAt) });
  let words = text(
    startedAt === undefined ? "export.download" : "export.download_again",
  );
  if (runs) words = text("export.runs");
  return (
    <li>
      <b className={styles["number"]} aria-hidden="true">
        {number}
      </b>
      <div>
        <b>{fileNameOf(number)}</b>
        <p className={styles["state"]}>
          {sizeText(text, approxBytes)}. {state}
        </p>
      </div>
      <Button
        size="small"
        icon="download"
        // It is busy, not gone: the person who pressed it keeps the focus.
        busy={runs || asking === number}
        offReason={isPartRunning && !runs ? text("export.wait") : undefined}
        label={text("export.button_name", { words, part: number })}
        onPress={() => {
          load(number);
        }}
      >
        {words}
      </Button>
    </li>
  );
}

export interface ExportPartsProps {
  prepared: PreparedExport;
  onNotice: (notice: Notice | null) => void;
  onOver: () => void;
  onNewList: () => void;
}

/** The parts, and what the page knows about them: that a download has started, never that it is ready. */
export function ExportParts({
  prepared: { view, startedAt, onItsWay },
  onNotice,
  onOver,
  onNewList,
}: ExportPartsProps): ReactElement {
  const text = useText();
  const parts = useParts(view.id, onNotice, onOver);
  const count = view.parts.length;
  const bytes = view.parts.reduce((sum, each) => sum + each.approxBytes, 0);
  return (
    <div className={styles["columns"]}>
      <div>
        <section className={styles["parts"]}>
          <h3>
            {text("export.parts", { count, size: sizeText(text, bytes) })}
          </h3>
          <ol>
            {view.parts.map((part) => (
              <PartRow
                key={part.number}
                part={part}
                startedAt={startedAt[part.number]}
                isOnItsWay={part.number === onItsWay}
                parts={parts}
              />
            ))}
          </ol>
          <p className={styles["small"]}>{text("export.cannot_see")}</p>
          <p className={styles["small"]}>
            {text("export.need_all", {
              count,
              first: fileNameOf(1),
              last: fileNameOf(count),
            })}
          </p>
          <p className={styles["small"]}>{text("export.missing_file")}</p>
          <p className={styles["small"]}>
            <strong>{text("export.missing_what_now")}</strong>
          </p>
          <p className={styles["muted"]}>
            {text("export.valid", { time: formatClock(view.endsAt) })}
          </p>
          <Button kind="quiet" size="small" onPress={onNewList}>
            {text("export.new_list")}
          </Button>
        </section>
      </div>
      <div>
        <NotEncrypted />
        <div>
          <p className={styles["notAll"]}>
            <strong>{text("export.not_all")}</strong>
          </p>
          <Disclosure title={text("export.not_inside")}>
            <NotInside />
            <p className={styles["small"]}>
              {text("export.missing_number", { first: fileNameOf(1) })}
            </p>
          </Disclosure>
          <Disclosure title={text("export.inside")}>
            <Inside />
          </Disclosure>
        </div>
      </div>
    </div>
  );
}
