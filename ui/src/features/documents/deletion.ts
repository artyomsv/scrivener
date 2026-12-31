import type { QueryClient } from "@tanstack/react-query";
import { apiFetch } from "../../api/apiFetch";
import { callInTime } from "../../api/callLimit";
import type {
  DocumentView,
  PageDocumentView,
  UploadView,
} from "../../api/generated";
import { LISTS, readListsAgain, uploadsQuery } from "./documentQueries";

// The deletion of a document or an upload (part 03, section 6, and part 08, section 14.6). The call sends
// what the dialog said, and the service deletes only this. So each fact here comes from an answer of the
// service, and the page works out none.

interface SeenRecord {
  id: string;
  version: number;
  /** Undefined: the record does not open, so nobody knows its name. */
  name?: string | undefined;
  /** The vault key for it is gone. The operator can perhaps still save it. */
  isOldKeyMissing: boolean;
}

export interface SeenDocument extends SeenRecord {
  kind: "document";
  /** No other document uses its file, so the file goes too. */
  isLast: boolean;
  /** Undefined for a document that does not open. */
  uploadId?: string | undefined;
}

export interface SeenUpload extends SeenRecord {
  kind: "upload";
  /** How many documents go with it. */
  documents: number;
}

/** What the dialog says, and so what the call sends. */
export type Seen = SeenDocument | SeenUpload;

/** Null: the service did not say if the file goes too. Then nothing can be asked, and nothing is sent. */
export function seenDocument(row: DocumentView): SeenDocument | null {
  if (row.sharesUpload === undefined) return null;
  return {
    kind: "document",
    id: row.id,
    version: row.version,
    name: row.name,
    isOldKeyMissing: row.oldKeyMissing === true,
    isLast: !row.sharesUpload,
    uploadId: row.uploadId,
  };
}

export function seenUpload(upload: UploadView): SeenUpload {
  return {
    kind: "upload",
    id: upload.id,
    version: upload.version,
    name: upload.name,
    isOldKeyMissing: upload.oldKeyMissing === true,
    documents: upload.documentIds.length,
  };
}

/**
 * The upload as the service has it now. The list comes first: it has each upload that is not read, and
 * each one that does not open, which the service does not give alone. Throws `not_found` if it is gone.
 */
export async function readUpload(
  client: QueryClient,
  uploadId: string,
): Promise<SeenUpload> {
  const listed = await client.query({ ...uploadsQuery, staleTime: 0 });
  const found = listed.find(({ id }) => id === uploadId);
  if (found !== undefined) return seenUpload(found);
  const alone = await callInTime("GET", (signal) =>
    apiFetch("/api/uploads/{uploadId}", {
      ids: { uploadId },
      signal,
      userAction: false,
    }),
  );
  return seenUpload(alone);
}

/** Sends exactly what the dialog said. With another state the service answers `version_conflict`. */
export async function sendDeletion(seen: Seen): Promise<void> {
  const { id, version } = seen;
  await callInTime("DELETE", (signal) =>
    seen.kind === "document"
      ? apiFetch("/api/documents/{documentId}", {
          method: "DELETE",
          ids: { documentId: id },
          // PLANTED FAULT 1: the page guesses that the file goes.
          query: { version, last: true },
          signal,
          userAction: true,
        })
      : apiFetch("/api/uploads/{uploadId}", {
          method: "DELETE",
          ids: { uploadId: id },
          query: { version, documents: seen.documents },
          signal,
          userAction: true,
        }),
  );
}

/** What is gone. With its last document an upload goes too, and with an upload each of its documents. */
export interface Gone {
  documentId?: string | undefined;
  uploadId?: string | undefined;
}

export function goneOf(seen: Seen): Gone {
  if (seen.kind === "upload") return { uploadId: seen.id };
  return {
    documentId: seen.id,
    ...(seen.isLast && { uploadId: seen.uploadId }),
  };
}

/**
 * What is gone leaves the lists at once, so nobody presses on it a second time. Then the service is asked:
 * a deletion moves the documents of the later pages, and the totals are new.
 */
export async function forgetDeleted(
  client: QueryClient,
  { documentId, uploadId }: Gone,
): Promise<void> {
  const isGone = (row: DocumentView): boolean =>
    row.id === documentId ||
    (uploadId !== undefined && row.uploadId === uploadId);
  // A read that began before the deletion would bring the row back.
  await client.cancelQueries(LISTS);
  await client.cancelQueries({ queryKey: uploadsQuery.queryKey });
  client.setQueriesData<PageDocumentView>(LISTS, (old) => {
    if (old === undefined) return old;
    const items = old.items.filter((row) => !isGone(row));
    const gone = old.items.length - items.length;
    return { ...old, items, total: Math.max(0, old.total - gone) };
  });
  client.setQueryData(uploadsQuery.queryKey, (old) =>
    old?.filter(({ id }) => id !== uploadId),
  );
  readListsAgain(client);
}
