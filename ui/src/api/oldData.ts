import type { Query, QueryClient } from "@tanstack/react-query";
import type { ChangeItem, ChangeKind } from "./generated";
import { READS } from "./queryKeys";

// What an item of GET /api/changes says about the data in memory (part 08, section 3.7).

/** Answers that show records of another kind too (part 03, section 12.1). */
const SHOWN_IN: Readonly<Partial<Record<ChangeKind, readonly string[]>>> = {
  unlock_method: READS["/api/vault"],
  key_change: READS["/api/vault"],
  account: READS["/api/me"],
};

/** The third part of their keys is the ID of the record itself. In other keys, it can be a parent. */
const OWN_ID: readonly ChangeKind[] = [
  "upload",
  "document",
  "agent_run",
  "period",
  "filing",
  "frozen_filing",
];

const UUID = /^[\da-f]{8}(?:-[\da-f]{4}){3}-[\da-f]{12}$/;

function isAbout(key: readonly unknown[], { kind, id }: ChangeItem): boolean {
  const [scope, ofKind, third] = key;
  const other = SHOWN_IN[kind];
  if (other !== undefined && scope === other[0] && ofKind === other[1]) {
    return true;
  }
  if (ofKind !== kind || kind === "document") return false;
  const isOther = typeof third === "string" && UUID.test(third) && third !== id;
  return !(isOther && OWN_ID.includes(kind));
}

export interface OldData {
  /** The version of an item does not count: a record can change without a higher one. */
  mark: (items: readonly ChangeItem[]) => void;
  markAll: () => void;
  stop: () => void;
}

/** Marks data as old. A read that runs may finish, and then one more follows. */
export function watchOldData(client: QueryClient): OldData {
  const cache = client.getQueryCache();
  const later = new Set<Query>();

  function readAgain(query: Query): void {
    void client.invalidateQueries({ queryKey: query.queryKey, exact: true });
  }

  function markThese(predicate: (query: Query) => boolean): void {
    for (const query of cache.findAll({ predicate })) {
      if (query.state.fetchStatus === "idle") readAgain(query);
      else later.add(query);
    }
  }

  const stop = cache.subscribe(
    ({ type, query }: { type: string; query: Query }) => {
      if (type === "removed") later.delete(query);
      else if (later.has(query) && query.state.fetchStatus === "idle") {
        later.delete(query);
        readAgain(query);
      }
    },
  );
  return {
    mark: (items) => {
      markThese(({ queryKey }) =>
        items.some((item) => isAbout(queryKey, item)),
      );
    },
    markAll: () => {
      markThese(() => true);
    },
    stop,
  };
}
