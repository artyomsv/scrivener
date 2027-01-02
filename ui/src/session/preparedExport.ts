import { useEffect, useSyncExternalStore } from "react";
import type { ExportView } from "../api/generated";
import { onLogout } from "./filesAtLogout";

// The list of parts of P26 (part 08). It is only in the memory of this page: a lock and another page leave
// it, and a reload or a logout ends it. It has numbers, sizes and times, and no name of a file. Its ID is
// of use only to the same login with an open vault, and only as long as the service keeps the plan.

export interface PreparedExport {
  view: ExportView;
  /** `loginMark` of GET /api/me. */
  loginMark: string | undefined;
  /** UTC, by the number of the part. The page knows only the start of a download, never its end. */
  startedAt: Readonly<Partial<Record<number, string>>>;
  /** The newest download of this page, until the service says that no part runs any more. */
  onItsWay?: number;
}

let prepared: PreparedExport | null = null;
const watchers = new Set<() => void>();

function show(next: PreparedExport | null): void {
  prepared = next;
  for (const tell of watchers) tell();
}

/** Takes the place of the older list: the service keeps only one plan for each person. */
export function keepExport(
  view: ExportView,
  loginMark: string | undefined,
): void {
  show({ view, loginMark, startedAt: {} });
}

export function dropExport(): void {
  if (prepared !== null) show(null);
}
onLogout(dropExport);

export function noteStarted(exportId: string, part: number, at: string): void {
  if (prepared?.view.id !== exportId) return;
  const startedAt = { ...prepared.startedAt, [part]: at };
  show({ ...prepared, startedAt, onItsWay: part });
}

/** The next part that runs is not from this page: the browser can start an old download again. */
export function noteEnded(exportId: string): void {
  if (prepared?.view.id !== exportId || prepared.onItsWay === undefined) return;
  const { view, loginMark, startedAt } = prepared;
  show({ view, loginMark, startedAt });
}

function watch(tell: () => void): () => void {
  watchers.add(tell);
  return () => {
    watchers.delete(tell);
  };
}

/** Null also for the list of another login, which goes for good. A missing mark says nothing. */
export function usePreparedExport(
  loginMark: string | undefined,
): PreparedExport | null {
  const kept = useSyncExternalStore(watch, () => prepared);
  const isOther =
    kept?.loginMark !== undefined &&
    loginMark !== undefined &&
    kept.loginMark !== loginMark;
  useEffect(() => {
    if (isOther) dropExport();
  }, [isOther]);
  return isOther ? null : kept;
}
