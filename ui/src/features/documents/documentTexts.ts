import type {
  DocumentView,
  ReadingState,
  UploadView,
} from "../../api/generated";
import type { IconName } from "../../design/primitives/Icon";
import { failureText } from "../../i18n/codeText";
import type { TextFunction } from "../../i18n/useText";

// The words of page P05 for a document, its file and the uploads in work (part 08, page P05 and section 6.5).

/** What the page needs of the file of a document or of an upload. */
type FileFacts = Pick<
  UploadView,
  "readingState" | "problem" | "contentDamaged" | "oldKeyMissing"
>;

const ENDINGS: Readonly<Record<string, readonly string[]>> = {
  "application/pdf": ["pdf"],
  "image/jpeg": ["jpg", "jpeg"],
  "image/png": ["png"],
};

const ICONS: Readonly<Record<ReadingState, IconName>> = {
  RECEIVING: "clock",
  STORED: "clock",
  READING: "clock",
  SPLIT_REVIEW: "split",
  READ: "document",
  FAILED: "cross",
  BLOCKED: "cross",
};

/** The name of a document has no ending, and a person can have typed one. Then it is not there twice. */
export function fileNameOf({
  name = "",
  mediaType = "",
}: DocumentView): string {
  const [first, ...others] = ENDINGS[mediaType] ?? [];
  if (first === undefined) return name;
  const has = [first, ...others].some((ending) =>
    name.toLowerCase().endsWith(`.${ending}`),
  );
  return has ? name : `${name}.${first}`;
}

/** True if nobody can open the record now. Then nobody may change it or write over it. */
export function isUnreadable({
  contentDamaged = false,
  oldKeyMissing = false,
}: Pick<DocumentView, "contentDamaged" | "oldKeyMissing">): boolean {
  return contentDamaged || oldKeyMissing;
}

/** A document that does not open has no name, so these words stand in its place. */
export function nameOf(text: TextFunction, row: DocumentView): string {
  if (row.name !== undefined) return row.name;
  return text(
    row.oldKeyMissing === true ? "documents.old_key" : "documents.damaged",
  );
}

/** The state of a file in words. A file that does not open has no state. */
export function fileWords(text: TextFunction, file: FileFacts): string {
  const { readingState, problem } = file;
  if (readingState === undefined) {
    return text(
      file.oldKeyMissing === true
        ? "documents.file_old_key"
        : "documents.file_damaged",
    );
  }
  if (readingState === "FAILED" && problem !== undefined) {
    return text("documents.failed_reason", {
      reason: failureText(text, problem),
    });
  }
  return text(`documents.reading_${readingState.toLowerCase()}`);
}

export function fileIcon({ readingState }: FileFacts): IconName {
  return readingState === undefined ? "alert" : ICONS[readingState];
}

export type WorkKind =
  "reading" | "waits" | "failed" | "decision" | "unreadable";

const WORK: Readonly<Record<ReadingState, WorkKind | null>> = {
  // The upload panel shows it with its progress. Without its content, the service deletes it by itself (L18).
  RECEIVING: null,
  STORED: "waits",
  READING: "reading",
  SPLIT_REVIEW: "decision",
  // The service does not list it.
  READ: null,
  FAILED: "failed",
  BLOCKED: "failed",
};

/** Null: the line "In work" does not count this upload. */
export function workKind({ readingState }: FileFacts): WorkKind | null {
  return readingState === undefined ? "unreadable" : WORK[readingState];
}

/**
 * True for the uploads that the line "In work" offers to delete: the reference shows "Delete" for a file
 * that waits, that failed and that has a virus. One that does not open can only go. A file that is read
 * now, or that waits for a decision, has other ways there.
 */
export function canDeleteWork(file: FileFacts): boolean {
  const kind = workKind(file);
  return kind === "waits" || kind === "failed" || kind === "unreadable";
}

/** For example "1 is read now, 2 wait". Only the kinds that are there. */
export function workWords(
  text: TextFunction,
  uploads: readonly FileFacts[],
): string {
  const kinds: readonly WorkKind[] = [
    "reading",
    "waits",
    "failed",
    "decision",
    "unreadable",
  ];
  return kinds
    .map((kind) => ({
      kind,
      count: uploads.filter((each) => workKind(each) === kind).length,
    }))
    .filter(({ count }) => count > 0)
    .map(({ kind, count }) => text(`documents.work_${kind}`, { count }))
    .join(", ");
}
