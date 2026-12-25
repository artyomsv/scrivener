import { useSyncExternalStore } from "react";
import { traceOf } from "../../design/errorTrace";

// What screen X4 shows under "Details". It is only in memory, and never holds a message of an error
// (part 08, section 2.5).

export interface SupportFacts {
  /** The page that is open, for example "P06". */
  pageId?: string;
  /** The build of the service (part 03, section 9). */
  version?: string;
  /** The class of the last error, and the page that was open then. */
  lastError?: { name: string; pageId?: string };
}

let facts: SupportFacts = {};
const readers = new Set<() => void>();

function subscribe(reader: () => void): () => void {
  readers.add(reader);
  return () => {
    readers.delete(reader);
  };
}

function change(next: SupportFacts): void {
  facts = next;
  for (const reader of readers) reader();
}

/** The router names the page, and the first answer of the service names the version. */
export function setSupportFacts(
  known: Pick<SupportFacts, "pageId" | "version">,
): void {
  change({ ...facts, ...known });
}

function rememberError(error: unknown): void {
  const { pageId } = facts;
  const { name } = traceOf(error);
  change({
    ...facts,
    lastError: pageId === undefined ? { name } : { name, pageId },
  });
}

export function useSupportFacts(): SupportFacts {
  return useSyncExternalStore(subscribe, () => facts);
}

/** For createRoot. Without them, React writes each error to the console. */
export const ROOT_HANDLERS = {
  onCaughtError: rememberError,
  onUncaughtError: rememberError,
  onRecoverableError: rememberError,
} as const;
