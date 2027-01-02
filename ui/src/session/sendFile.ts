import { ApiFault } from "../api/apiError";
import { announceUpload, hasArrived, sendContent } from "../api/upload";
import { OtherLogin, requireOwner } from "./fileOwner";
import type { CheckedFile, PendingFile } from "./pendingFiles";

// One file of the queue in pendingFiles.ts: its announcement, its content, and the tries (part 08,
// section 3.5).

/** L18. After it, the service has deleted an upload without its content. */
const UNFINISHED_MILLISECONDS = 60 * 60_000;
const LONGEST_PAUSE_SECONDS = 30;
/** A slow line can look like a wrong size to the service. A file that is really wrong must end. */
const MOST_MISMATCHES = 3;

/**
 * These come to an end by themselves, so the next try comes soon. After all others, except those of
 * needsRest, only a person can do something.
 */
const REPEATED = ["network", "too_many_requests"];

interface Announcement {
  key: string;
  madeAt: number;
  uploadId?: string;
}

/** What only the queue knows of a file that has no end yet. */
export interface Sending extends CheckedFile {
  id: string;
  announcement?: Announcement | undefined;
  mismatches: number;
}

export interface Try {
  signal: AbortSignal;
  userAction: boolean;
  report: (part: Partial<PendingFile>) => void;
}

function isOld({ madeAt }: Announcement): boolean {
  return Date.now() - madeAt >= UNFINISHED_MILLISECONDS;
}

export function pause(seconds: number, signal: AbortSignal): Promise<void> {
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

/**
 * For the browser, a file that changed or went away looks like a lost connection, each time again. Its size
 * and its time in `File` stay the old ones, so only a read shows the change.
 */
async function requireSameFile(file: File): Promise<void> {
  try {
    await file.slice(0, 1).arrayBuffer();
  } catch {
    // The error of the browser can name the file.
    throw new ApiFault({ status: 0, code: "file_changed" }, "PUT");
  }
}

/** Gives the ID of the upload. The login can have changed since `requireOwner`, and only the service sees it. */
async function announce(
  { file, mediaType }: Sending,
  { key }: Announcement,
  loginMark: string,
  { signal, userAction }: Try,
): Promise<string> {
  try {
    const upload = await announceUpload({
      file,
      mediaType,
      idempotencyKey: key,
      loginMark,
      signal,
      userAction,
    });
    return upload.id;
  } catch (fault) {
    if (!(fault instanceof ApiFault) || fault.code !== "other_login") {
      throw fault;
    }
    // If the files are gone already, the ones of now are not of this login.
    signal.throwIfAborted();
    throw new OtherLogin();
  }
}

async function announceAndSend(
  sending: Sending,
  announcement: Announcement,
  loginMark: string,
  now: Try,
): Promise<void> {
  const { file } = sending;
  const { signal, report } = now;
  announcement.uploadId ??= await announce(
    sending,
    announcement,
    loginMark,
    now,
  );
  await sendContent({
    uploadId: announcement.uploadId,
    file,
    signal,
    onProgress: (sentBytes) => {
      report({ sentBytes });
    },
  });
}

/** Ends when the service has the file. */
async function sendOnce(sending: Sending, now: Try): Promise<void> {
  const { signal } = now;
  let loginMark = await requireOwner(signal);
  signal.throwIfAborted();
  const old = sending.announcement;
  if (old !== undefined && isOld(old)) {
    // The content can be there, and only its answer got lost.
    if (old.uploadId !== undefined && (await hasArrived(old.uploadId, signal)))
      return;
    sending.announcement = undefined;
    // The call took its time, and the login can have changed.
    loginMark = await requireOwner(signal);
    signal.throwIfAborted();
  }
  sending.announcement ??= { key: crypto.randomUUID(), madeAt: Date.now() };
  const { announcement } = sending;
  try {
    await announceAndSend(sending, announcement, loginMark, now);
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
      await sendOnce(sending, { ...now, userAction: false });
      return;
    }
    throw fault;
  }
}

/**
 * The next try comes only after a long time, so the file gives its place to another one. A file that waits for
 * room in the vault can get a pause of an hour.
 */
export function needsRest({ code, retryAfterSeconds = 0 }: ApiFault): boolean {
  if (code === "service_unavailable") return true;
  return (
    code === "too_many_requests" && retryAfterSeconds > LONGEST_PAUSE_SECONDS
  );
}

/** True if the same call can work the next time. */
function isRepeated(sending: Sending, fault: ApiFault): boolean {
  const { code } = fault;
  if (needsRest(fault)) return false;
  if (code !== "size_mismatch") return REPEATED.includes(code);
  sending.mismatches += 1;
  return sending.mismatches <= MOST_MISMATCHES;
}

/** Throws each fault that the next try would meet too, and those of needsRest. */
export async function sendUntilThere(
  sending: Sending,
  { signal, userAction, report }: Try,
): Promise<void> {
  for (let failures = 0; ; failures += 1) {
    try {
      const isAction = userAction && failures === 0;
      await sendOnce(sending, { signal, userAction: isAction, report });
      return;
    } catch (fault) {
      if (!(fault instanceof ApiFault) || !isRepeated(sending, fault)) {
        throw fault;
      }
      if (fault.code !== "too_many_requests") {
        await requireSameFile(sending.file);
      }
      report({ state: "LOST", sentBytes: 0, problem: fault });
      const own = Math.min(2 ** failures, LONGEST_PAUSE_SECONDS);
      await pause(Math.max(own, fault.retryAfterSeconds ?? 0), signal);
      report({ state: "SENDING", problem: undefined });
    }
  }
}
