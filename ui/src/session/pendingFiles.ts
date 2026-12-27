import { useSyncExternalStore } from "react";
import { type ApiError, ApiFault } from "../api/apiError";
import { clearAtLock } from "../api/openedData";
import { announceUpload, hasArrived, sendContent } from "../api/upload";
import { lockedPage, watchLockedPage } from "./lockedPage";
import { openPeriod } from "./openPeriod";

// The files that a person chose, and the queue that sends them (part 08, sections 3.5 and 4). They live
// only as long as this page. The name of a file is content: it is in no message and in no address.

/** L14 */
const PARALLEL = 3;
/** L18. After it, the service has deleted an upload without its content. */
const UNFINISHED_MILLISECONDS = 60 * 60_000;
const LONGEST_PAUSE_SECONDS = 30;

/** These come to an end by themselves. After all others, only a person can do something. */
const REPEATED = ["network", "service_unavailable", "too_many_requests"];

/**
 * "LOST": the last try did not work, and the next one comes by itself. "SENT" goes away at a lock.
 */
export type SendState = "WAITING" | "SENDING" | "LOST" | "SENT" | "REFUSED";

export interface CheckedFile {
  file: File;
  /** From the first bytes, not from the name. */
  mediaType: string;
}

export interface PendingFile {
  /** Only for this page. The service does not know it. */
  id: string;
  file: File;
  state: SendState;
  sentBytes: number;
  /** Why it is "LOST" or "REFUSED". The code "file_changed" is only of this page. */
  problem?: ApiError | undefined;
}

interface Announcement {
  key: string;
  madeAt: number;
  uploadId?: string;
}

/** What only the queue knows of a file that has no end yet. */
interface Sending extends CheckedFile {
  id: string;
  isRunning: boolean;
  removal: AbortController;
  announcement?: Announcement | undefined;
}

let files: readonly PendingFile[] = [];
const queue = new Map<string, Sending>();
const watchers = new Set<() => void>();

function show(next: readonly PendingFile[]): void {
  files = next;
  for (const tell of watchers) tell();
}

function change(id: string, part: Partial<PendingFile>): void {
  show(files.map((each) => (each.id === id ? { ...each, ...part } : each)));
}

function isStopped(): boolean {
  const { isLocked, isAway } = lockedPage();
  return isLocked || isAway !== undefined;
}

function isOld({ madeAt }: Announcement): boolean {
  return Date.now() - madeAt >= UNFINISHED_MILLISECONDS;
}

function pause(seconds: number, signal: AbortSignal): Promise<void> {
  signal.throwIfAborted();
  return new Promise((resolve, reject) => {
    function stop(): void {
      clearTimeout(timer);
      reject(new DOMException("The pause was stopped", "AbortError"));
    }
    const timer = setTimeout(() => {
      signal.removeEventListener("abort", stop);
      resolve();
    }, seconds * 1000);
    signal.addEventListener("abort", stop, { once: true });
  });
}

/** For the browser, a file that changed or went away looks like a lost connection, each time again. */
async function requireSameFile(file: File): Promise<void> {
  try {
    await file.slice(0, 1).arrayBuffer();
  } catch {
    // The error of the browser can name the file.
    throw new ApiFault({ status: 0, code: "file_changed" }, "PUT");
  }
}

async function announceAndSend(
  { id, file, mediaType }: Sending,
  announcement: Announcement,
  signal: AbortSignal,
  userAction: boolean,
): Promise<void> {
  announcement.uploadId ??= (
    await announceUpload({
      file,
      mediaType,
      idempotencyKey: announcement.key,
      signal,
      userAction,
    })
  ).id;
  await sendContent({
    uploadId: announcement.uploadId,
    file,
    signal,
    onProgress: (sentBytes) => {
      change(id, { sentBytes });
    },
  });
}

/** Ends when the service has the file. */
async function sendOnce(
  sending: Sending,
  signal: AbortSignal,
  userAction: boolean,
): Promise<void> {
  const old = sending.announcement;
  if (old !== undefined && isOld(old)) {
    // The content can be there, and only its answer got lost.
    if (old.uploadId !== undefined && (await hasArrived(old.uploadId, signal)))
      return;
    sending.announcement = undefined;
  }
  sending.announcement ??= { key: crypto.randomUUID(), madeAt: Date.now() };
  const { announcement } = sending;
  try {
    await announceAndSend(sending, announcement, signal, userAction);
  } catch (fault) {
    const code = fault instanceof ApiFault ? fault.code : "";
    const isConflict = code === "state_conflict";
    const { uploadId } = announcement;
    // The answer of an earlier try got lost, but its content is there.
    if (isConflict && uploadId !== undefined) {
      if (await hasArrived(uploadId, signal)) return;
    }
    // Its time ended during the call. A new announcement is young, so this happens once.
    if ((isConflict || code === "not_found") && isOld(announcement)) {
      await sendOnce(sending, signal, false);
      return;
    }
    throw fault;
  }
}

async function sendUntilThere(
  sending: Sending,
  signal: AbortSignal,
  userAction: boolean,
): Promise<void> {
  for (let failures = 0; ; failures += 1) {
    try {
      await sendOnce(sending, signal, userAction && failures === 0);
      return;
    } catch (fault) {
      if (!(fault instanceof ApiFault) || !REPEATED.includes(fault.code)) {
        throw fault;
      }
      if (fault.code === "network") await requireSameFile(sending.file);
      change(sending.id, { state: "LOST", sentBytes: 0, problem: fault });
      const own = Math.min(2 ** failures, LONGEST_PAUSE_SECONDS);
      await pause(Math.max(own, fault.retryAfterSeconds ?? 0), signal);
      change(sending.id, { state: "SENDING", problem: undefined });
    }
  }
}

/** True if the file waits for the unlock. A lock stops each call, and it is no fault of the file. */
function isOfLock(fault: unknown): boolean {
  if (!(fault instanceof ApiFault)) {
    return fault instanceof DOMException && fault.name === "AbortError";
  }
  return fault.code === "vault_locked" && isStopped();
}

/** Never the text of an unknown error: it can hold the name of the file. */
function problemOf(fault: unknown): ApiError {
  return fault instanceof ApiFault
    ? fault
    : { status: 0, code: "internal_error" };
}

async function run(sending: Sending, userAction: boolean): Promise<void> {
  const { id, file, removal } = sending;
  const signal = AbortSignal.any([openPeriod().signal, removal.signal]);
  sending.isRunning = true;
  change(id, { state: "SENDING" });
  try {
    await sendUntilThere(sending, signal, userAction);
    queue.delete(id);
    change(id, { state: "SENT", sentBytes: file.size });
  } catch (fault) {
    if (isOfLock(fault)) {
      change(id, { state: "WAITING", sentBytes: 0, problem: undefined });
    } else {
      queue.delete(id);
      change(id, { state: "REFUSED", sentBytes: 0, problem: problemOf(fault) });
    }
  }
  sending.isRunning = false;
  startWaiting();
}

/** A file that starts later than the click does not count as an action of the user. */
function startWaiting(isUserStart = false): void {
  let userAction = isUserStart;
  for (const sending of queue.values()) {
    const running = [...queue.values()].filter((each) => each.isRunning);
    if (isStopped() || running.length >= PARALLEL) return;
    if (sending.isRunning) continue;
    void run(sending, userAction);
    userAction = false;
  }
}

/** One import: a person has chosen or dropped these files. */
export function sendFiles(checked: readonly CheckedFile[]): void {
  const added = checked.map(({ file, mediaType }): Sending => ({
    id: crypto.randomUUID(),
    file,
    mediaType,
    isRunning: false,
    removal: new AbortController(),
  }));
  for (const sending of added) queue.set(sending.id, sending);
  show([
    ...files,
    ...added.map(({ id, file }): PendingFile => ({
      id,
      file,
      state: "WAITING",
      sentBytes: 0,
    })),
  ]);
  startWaiting(true);
}

/** Stops it, if it runs. The service deletes an upload without its content by itself (L18). */
export function removeFile(id: string): void {
  const sending = queue.get(id);
  queue.delete(id);
  show(files.filter((each) => each.id !== id));
  sending?.removal.abort();
}

/** At a logout. The next user of this tab must not send them. */
export function dropPendingFiles(): void {
  const dropped = [...queue.values()];
  queue.clear();
  show([]);
  for (const { removal } of dropped) removal.abort();
}

export function pendingFiles(): readonly PendingFile[] {
  return files;
}

/** The only fact about them that a locked page shows. */
export function countUnsent(all: readonly PendingFile[]): number {
  return all.filter(({ state }) => state !== "SENT" && state !== "REFUSED")
    .length;
}

function watch(tell: () => void): () => void {
  watchers.add(tell);
  return () => {
    watchers.delete(tell);
  };
}

export function usePendingFiles(): readonly PendingFile[] {
  return useSyncExternalStore(watch, pendingFiles);
}

// What the service has is data of the vault.
clearAtLock(() => {
  show(files.filter(({ state }) => state !== "SENT"));
});

// After an unlock in this tab or in another one, the files go on.
watchLockedPage(() => {
  startWaiting();
});
