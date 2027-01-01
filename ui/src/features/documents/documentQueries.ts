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

/** Each page of the list that the page has read. */
export const LISTS = { queryKey: [...READS["/api/documents/query"], "list"] };
/**
 * So many other pages are read at most to find one document again: 1,000 documents around the page on
 * the screen. The pages come one after the other, and the service limits the requests of one second (AP14).
 */
const MOST_OTHER_PAGES = 20;

/** One page of the documents, newest first. While the next page loads, the old rows stay. */
export function documentListQuery(offset: number) {
  const query = { offset, limit: PAGE_SIZE };
  return queryOptions({
    queryKey: keys.documentList(query),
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

/** The first rows of all other pages of the list. The page next to this one comes first. */
function otherPages(offset: number, total: number): number[] {
  const all = Array.from(
    { length: Math.ceil(total / PAGE_SIZE) },
    (_, index) => index * PAGE_SIZE,
  );
  return all
    .filter((from) => from !== offset)
    .sort((one, other) => Math.abs(one - offset) - Math.abs(other - offset));
}

/**
 * The document as the service has it now, after somebody else changed it. It comes from the list, so the
 * access log gets no line "opened". The page on the screen is read first, so it is new too. An upload or
 * a deletion on another device can have moved the document to another page: then the other pages are
 * read, but not more than MOST_OTHER_PAGES. Only a document that no page has is gone. If pages are left
 * that nobody read, nobody knows it: then the fault is the conflict again, and nothing says "gone".
 */
export async function readDocumentAgain(
  client: QueryClient,
  offset: number,
  documentId: string,
): Promise<DocumentView> {
  const read = (from: number): Promise<PageDocumentView> =>
    client.query({ ...documentListQuery(from), staleTime: 0 });
  const isIt = ({ id }: DocumentView): boolean => id === documentId;
  const shown = await read(offset);
  const here = shown.items.find(isIt);
  if (here !== undefined) return here;
  const others = otherPages(offset, shown.total);
  for (const from of others.slice(0, MOST_OTHER_PAGES)) {
    const found = (await read(from)).items.find(isIt);
    if (found !== undefined) return found;
  }
  const isUnknown = others.length > MOST_OTHER_PAGES;
  throw new ApiFault(
    isUnknown
      ? { status: 409, code: "version_conflict" }
      : { status: 404, code: "not_found" },
    "POST",
  );
}

/**
 * Reads the original into the memory of the page and saves it from there. The name of the file is in no
 * address and in no header: the browser gets it only in the page (part 08, section 3.6).
 */
export async function downloadOriginal(row: DocumentView): Promise<void> {
  const file = await apiFile("/api/documents/{documentId}/content", {
    ids: { documentId: row.id },
    userAction: true,
  });
  saveFile(file, fileNameOf(row));
}
