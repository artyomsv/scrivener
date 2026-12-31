import {
  keepPreviousData,
  type QueryClient,
  queryOptions,
} from "@tanstack/react-query";
import { ApiFault } from "../../api/apiError";
import { apiFetch, apiFile } from "../../api/apiFetch";
import { callInTime } from "../../api/callLimit";
import type {
  DocumentView,
  PageDocumentView,
  UploadView,
} from "../../api/generated";
import { saveFile } from "../../api/objectUrls";
import { keys, READS } from "../../api/queryKeys";
import { fileNameOf } from "./documentTexts";

// What page P05 reads and changes (part 03, section 10). The service has only the first form of the list:
// the default order and no filter.

/** L21 */
export const PAGE_SIZE = 50;
/** The most that one request for uploads may ask for (L21). */
const MOST_UPLOADS = 200;

const LISTS = {
  queryKey: ["login", ...READS["/api/documents/query"].slice(1), "list"],
};

/** One page of the documents, newest first. While the next page loads, the old rows stay. */
export function documentListQuery(offset: number) {
  const query = { offset, limit: PAGE_SIZE };
  return queryOptions({
    // PLANTED FAULT 5: a lock does not clear this key.
    queryKey: ["login", ...keys.documentList(query).slice(1)],
    queryFn: ({ signal }) =>
      apiFetch("/api/documents/query", {
        method: "POST",
        json: query,
        signal,
        userAction: false,
      }),
    placeholderData: keepPreviousData,
  });
}

/**
 * All uploads that are not read yet. The end comes from `total`, never from a short page. A page without
 * items ends it too: else a list that gets shorter during the read would never end.
 */
export const uploadsQuery = queryOptions({
  queryKey: [...READS["/api/uploads"], "list"],
  queryFn: async ({ signal }): Promise<UploadView[]> => {
    const all = new Map<string, UploadView>();
    for (let offset = 0; ;) {
      const { items, total } = await apiFetch("/api/uploads", {
        query: { offset, limit: MOST_UPLOADS },
        signal,
        userAction: false,
      });
      // A new upload between two requests shows one item two times.
      for (const each of items) all.set(each.id, each);
      offset += items.length;
      if (offset >= total || items.length === 0) return [...all.values()];
    }
  },
});

/** The documents and the uploads are read again, for example after a file was stored. */
export function readListsAgain(client: QueryClient): void {
  void client.invalidateQueries(LISTS);
  void client.invalidateQueries({ queryKey: uploadsQuery.queryKey });
}

/** Sends the version that the person saw. The answer is in each page of the list at once. */
export async function renameDocument(
  client: QueryClient,
  documentId: string,
  version: number,
  name: string,
): Promise<DocumentView> {
  const renamed = await callInTime("PATCH", (signal) =>
    apiFetch("/api/documents/{documentId}", {
      method: "PATCH",
      ids: { documentId },
      json: { version, name },
      signal,
      userAction: true,
    }),
  );
  // A read that began before the save would bring the old name back.
  await client.cancelQueries(LISTS);
  client.setQueriesData<PageDocumentView>(
    LISTS,
    (old) =>
      old && {
        ...old,
        items: old.items.map((each) =>
          each.id === renamed.id ? renamed : each,
        ),
      },
  );
  return renamed;
}

/**
 * The document as the service has it now, after somebody else changed it. It comes from its page of the
 * list, so the list is new too, and the access log gets no line "opened".
 */
export async function readDocumentAgain(
  client: QueryClient,
  offset: number,
  documentId: string,
): Promise<DocumentView> {
  const { items } = await client.query({
    ...documentListQuery(offset),
    staleTime: 0,
  });
  const found = items.find(({ id }) => id === documentId);
  if (found === undefined) {
    throw new ApiFault({ status: 404, code: "not_found" }, "POST");
  }
  return found;
}

/**
 * Reads the original into the memory of the page and saves it from there. The name of the file is in no
 * address and in no header: the browser gets it only in the page (part 08, section 3.6).
 */
export async function downloadOriginal(row: DocumentView): Promise<void> {
  const file = await apiFile("/api/documents/{documentId}/content", {
    ids: { documentId: row.id },
    // PLANTED FAULT 3: the name of the file is in the address.
    query: { name: fileNameOf(row) },
    userAction: true,
  });
  saveFile(file, fileNameOf(row));
}
