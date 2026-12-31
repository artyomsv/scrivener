import type { TextFunction } from "../../i18n/useText";
import type { Seen } from "./deletion";

// The words of D-DELETE for a document and for an upload (part 08, section 14.6). They say what goes for
// ever, and they come only from what the service said.

export interface DeleteWords {
  title: string;
  /** Set for a record whose vault key is gone: after the deletion nobody can save it. */
  warning?: string;
  /** What goes, and what stays. */
  lines: string[];
  /** The button names the act, never "OK". */
  button: string;
  /** For the toast after the deletion. */
  done: string;
}

function documentLines(
  text: TextFunction,
  isLast: boolean,
  becameLast: boolean,
): string[] {
  if (!isLast) {
    return [
      text("documents.delete_shared"),
      text("documents.delete_scan_stays"),
    ];
  }
  const lines = [text("documents.delete_last")];
  // The person read before that the scan stays. Now it goes, so the dialog says it in plain words.
  if (becameLast) lines.push(text("documents.delete_scan_goes"));
  return lines;
}

/**
 * @param becameLast the dialog said before that the scan stays, and now this is its last document
 */
export function deleteWords(
  text: TextFunction,
  seen: Seen,
  becameLast = false,
): DeleteWords {
  const { name } = seen;
  const isDocument = seen.kind === "document";
  const lines = isDocument
    ? documentLines(text, seen.isLast, becameLast)
    : [
        seen.documents === 0
          ? text("documents.delete_file")
          : text("documents.delete_file_documents", { count: seen.documents }),
      ];
  // A damaged record has no name, and the dialog must not look as if it forgot it.
  if (name === undefined && !seen.isOldKeyMissing) {
    lines.unshift(text("documents.delete_damaged"));
  }
  let button = text("documents.delete_document");
  if (!isDocument) {
    button =
      seen.documents === 0
        ? text("documents.delete_only_file")
        : text("documents.delete_file_and", { count: seen.documents });
  }
  const kind = isDocument ? "document" : "file";
  return {
    title:
      name === undefined
        ? text(`documents.delete_title_${kind}`)
        : text("documents.delete_title", { name }),
    ...(seen.isOldKeyMissing && { warning: text("documents.delete_old_key") }),
    lines,
    button,
    done:
      name === undefined
        ? text(`documents.deleted_${kind}`)
        : text("documents.deleted", { name }),
  };
}
