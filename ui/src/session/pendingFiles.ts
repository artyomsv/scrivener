import { useSyncExternalStore } from "react";
import { type ApiError, ApiFault } from "../api/apiError";
import { clearAtLock } from "../api/openedData";
import { OtherLogin, requireOwner, takeOwner } from "./fileOwner";
import { onLogout } from "./filesAtLogout";
import { lockedPage, watchLockedPage } from "./lockedPage";
import { openPeriod } from "./openPeriod";
import { needsRest, pause, type Sending, sendUntilThere } from "./sendFile";

// The files that a person chose, and the queue that sends them (part 08, sections 3.5 and 4). They live
// only as long as this page. The name of a file is content: it is in no message and in no address.

/** L14 */
const PARALLEL = 3;
/** The service is not ready, or it names a long time. Each try can send the whole file, so these pauses are longer. */
const FIRST_REST_SECONDS = 5;
const LONGEST_REST_SECONDS = 300;

/**
 * "LOST": the last try did not work, and the next one comes by itself. "SENT" goes away at a lock.
 */
export type SendState = "WAITING" | "SENDING" | "LOST" | "SENT" | "REFUSED";

export interface CheckedFile {
  file: File;
  /** From the first bytes, not from the name. */
  mediaType: string;
}

/** The page has refused it before the first request. It is only in the list, and nothing sends it. */
export interface RefusedFile {
  file: File;
  problem: ApiError;
}

export type ChosenFile = CheckedFile | RefusedFile;

export interface PendingFile {
  /** Only for this page. The service does not know it. */
  id: string;
  file: File;
  state: SendState;
  sentBytes: number;
  /** Why it is "LOST" or "REFUSED". The code "file_changed" is only of this page. */
  problem?: ApiError | undefined;
  /** How long the queue waits before the next try of a file that rests. It can be longer than `Retry-After`. */
  restSeconds?: number | undefined;
  /** Only for "SENT": the upload that the service made of it. The dialog that deletes needs it. */
  uploadId?: string | undefined;
}

/** "RESTS": it waits for the service, and another file can have its place. */
interface Queued extends Sending {
  step: "WAITS" | "RUNS" | "RESTS";
  /** Rests since the last unlock. */
  outages: number;
  removal: AbortController;
}

let files: readonly PendingFile[] = [];
/** The files of another login were removed. It says nothing about them or about the person. */
let isOtherLogin = false;
const queue = new Map<string, Queued>();
/** See holdFiles. */
let holds = 0;
let calls = new AbortController();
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
  return isLocked || isAway !== undefined || holds > 0;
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

function signalOf({ removal }: Queued): AbortSignal {
  return AbortSignal.any([openPeriod().signal, removal.signal, calls.signal]);
}

/** Gives its place to another file. A lock ends the rest, and then the unlock starts the file. */
async function rest(sending: Queued, fault: ApiFault): Promise<void> {
  const signal = signalOf(sending);
  const own = FIRST_REST_SECONDS * 2 ** sending.outages;
  const restSeconds = Math.max(
    Math.min(own, LONGEST_REST_SECONDS),
    fault.retryAfterSeconds ?? 0,
  );
  sending.step = "RESTS";
  sending.outages += 1;
  const lost = { state: "LOST", sentBytes: 0, problem: fault } as const;
  change(sending.id, { ...lost, restSeconds });
  try {
    await pause(restSeconds, signal);
  } catch {
    sending.outages = 0;
  }
  sending.step = "WAITS";
  const waits = { state: "WAITING", problem: undefined } as const;
  change(sending.id, { ...waits, restSeconds: undefined });
  startWaiting();
}

/** After a try that the same file cannot repeat at once. */
function endRun(sending: Queued, fault: unknown): void {
  const { id } = sending;
  sending.step = "WAITS";
  if (fault instanceof OtherLogin) {
    dropFilesOfOtherLogin();
  } else if (isOfLock(fault)) {
    sending.outages = 0;
    change(id, { state: "WAITING", sentBytes: 0, problem: undefined });
  } else if (fault instanceof ApiFault && needsRest(fault)) {
    void rest(sending, fault);
  } else {
    queue.delete(id);
    change(id, { state: "REFUSED", sentBytes: 0, problem: problemOf(fault) });
  }
}

async function run(sending: Queued, userAction: boolean): Promise<void> {
  const { id, file } = sending;
  sending.step = "RUNS";
  change(id, { state: "SENDING" });
  try {
    await sendUntilThere(sending, {
      signal: signalOf(sending),
      userAction,
      report: (part) => {
        change(id, part);
      },
    });
    queue.delete(id);
    const uploadId = sending.announcement?.uploadId;
    change(id, { state: "SENT", sentBytes: file.size, uploadId });
  } catch (fault) {
    endRun(sending, fault);
  }
  startWaiting();
}

/** A file that starts later than the click does not count as an action of the user. */
function startWaiting(isUserStart = false): void {
  let userAction = isUserStart;
  for (const sending of queue.values()) {
    const running = [...queue.values()].filter(({ step }) => step === "RUNS");
    if (isStopped() || running.length >= PARALLEL) return;
    if (sending.step !== "WAITS") continue;
    void run(sending, userAction);
    userAction = false;
  }
}

/** A refused file goes only into the list, all others also into the queue. */
function add(chosen: ChosenFile): PendingFile {
  const id = crypto.randomUUID();
  const { file } = chosen;
  if ("problem" in chosen) {
    const { problem } = chosen;
    return { id, file, state: "REFUSED", sentBytes: 0, problem };
  }
  queue.set(id, {
    id,
    file,
    mediaType: chosen.mediaType,
    step: "WAITS",
    mismatches: 0,
    outages: 0,
    removal: new AbortController(),
  });
  return { id, file, state: "WAITING", sentBytes: 0 };
}

/**
 * One import: a person has chosen or dropped these files.
 *
 * @param loginMark of GET /api/me. The files go only to the vault of this login
 */
export function sendFiles(
  chosen: readonly ChosenFile[],
  loginMark: string | undefined,
): void {
  isOtherLogin = false;
  if (!takeOwner(loginMark)) dropFilesOfOtherLogin();
  show([...files, ...chosen.map(add)]);
  startWaiting(true);
}

/** Stops it, if it runs. The service deletes an upload without its content by itself (L18). */
export function removeFile(id: string): void {
  const sending = queue.get(id);
  queue.delete(id);
  show(files.filter((each) => each.id !== id));
  sending?.removal.abort();
}

function dropAll(): void {
  const dropped = [...queue.values()];
  queue.clear();
  show([]);
  for (const { removal } of dropped) removal.abort();
}

/** At a logout. The next user of this tab must not send or see them. */
export function dropPendingFiles(): void {
  isOtherLogin = false;
  dropAll();
}
onLogout(dropPendingFiles);

function dropFilesOfOtherLogin(): void {
  if (files.length > 0) isOtherLogin = true;
  queue.clear();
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

/**
 * True after files were removed because the login changed, until the next choice of files or a logout. The page
 * then says it, without a name and without a number: they are of another person.
 */
export function useFilesOfOtherLogin(): boolean {
  return useSyncExternalStore(watch, wereFilesOfOtherLogin);
}

export function wereFilesOfOtherLogin(): boolean {
  return isOtherLogin;
}

// What the service has is data of the vault.
clearAtLock(() => {
  show(files.filter(({ state }) => state !== "SENT"));
});

/** Also for files that wait for nothing any more: their names are on the page. */
async function dropFilesOfOthers(): Promise<void> {
  try {
    await requireOwner();
  } catch (fault) {
    if (fault instanceof OtherLogin) dropFilesOfOtherLogin();
    // Without an answer, the files in the queue ask again. Refused files alone have no next question.
    else if (queue.size === 0) dropPendingFiles();
  }
}

/** After an unlock in this tab or in another one, the files go on, if it is still the same login. */
function goOn(): void {
  if (isStopped() || files.length === 0) return;
  void dropFilesOfOthers();
  startWaiting();
}
watchLockedPage(goOn);

/**
 * Before a new unlock while the vault is open. The service refuses a file at its end if the session of its
 * start is over, and the page would take that for a lock. So the files that run stop. After the returned
 * function they go again.
 */
export function holdFiles(): () => void {
  let isHeld = true;
  holds += 1;
  calls.abort();
  calls = new AbortController();
  return () => {
    if (!isHeld) return;
    isHeld = false;
    holds -= 1;
    goOn();
  };
}
