import { ApiFault } from "./apiError";
import { apiFetch, type CallRequest, type Transport } from "./apiFetch";
import { callInTime } from "./callLimit";
import type { UploadView } from "./generated";

// The two calls that send one file (part 08, section 3.5). session/pendingFiles.ts decides when.

/**
 * A call that does not move for so long is a lost one. The whole call has no limit: a large file on a slow line
 * needs minutes. Not less, because the browser counts bytes that still wait in the device.
 */
const STILL_MILLISECONDS = 120_000;

function headersOf(call: XMLHttpRequest): Headers {
  const lines = call
    .getAllResponseHeaders()
    .trim()
    .split(/[\r\n]+/);
  return new Headers(
    lines.flatMap((line): [string, string][] => {
      const colon = line.indexOf(":");
      return colon > 0
        ? [[line.slice(0, colon), line.slice(colon + 1).trim()]]
        : [];
    }),
  );
}

/** Undefined without an answer. Another address is a redirect, and apiFetch follows none. */
function answerOf(call: XMLHttpRequest, address: string): Response | undefined {
  const asked = new URL(address, window.location.href).href;
  if (call.status === 0 || call.responseURL !== asked) return undefined;
  return new Response(call.responseText === "" ? null : call.responseText, {
    status: call.status,
    headers: headersOf(call),
  });
}

function send(
  address: string,
  { method, headers, body, signal }: CallRequest,
  onProgress: (sentBytes: number) => void,
): Promise<Response> {
  signal.throwIfAborted();
  return new Promise((resolve, reject) => {
    const call = new XMLHttpRequest();
    let timer: ReturnType<typeof setTimeout> | undefined;
    function stop(): void {
      call.abort();
    }
    function moved(): void {
      clearTimeout(timer);
      timer = setTimeout(stop, STILL_MILLISECONDS);
    }
    call.open(method, address);
    headers.forEach((value, name) => {
      call.setRequestHeader(name, value);
    });
    call.upload.addEventListener("progress", ({ loaded }) => {
      moved();
      onProgress(loaded);
    });
    // Comes after an answer, an error and a stop.
    call.addEventListener("loadend", () => {
      clearTimeout(timer);
      signal.removeEventListener("abort", stop);
      const answer = answerOf(call, address);
      if (answer === undefined) reject(new Error("There was no answer"));
      else resolve(answer);
    });
    signal.addEventListener("abort", stop);
    moved();
    call.send(body);
  });
}

export interface Announced {
  file: File;
  mediaType: string;
  /** The same one again after a lost answer. Then the service gives the same upload. */
  idempotencyKey: string;
  /** Of the login whose file it is, not of the login that the browser has now. */
  loginMark: string;
  signal: AbortSignal;
  userAction: boolean;
}

/** The name of the file goes only into the body of this call. */
export function announceUpload(announced: Announced): Promise<UploadView> {
  const { file, mediaType, idempotencyKey, loginMark, signal, userAction } =
    announced;
  return callInTime("POST", (limit) =>
    apiFetch("/api/uploads", {
      method: "POST",
      json: { name: file.name, sizeBytes: file.size, mediaType },
      idempotencyKey,
      loginMark,
      signal: AbortSignal.any([limit, signal]),
      userAction,
    }),
  );
}

export interface Content {
  uploadId: string;
  /** The browser reads it piece by piece while it sends. */
  file: File;
  signal: AbortSignal;
  onProgress: (sentBytes: number) => void;
}

export function sendContent(content: Content): Promise<UploadView> {
  const { uploadId, file, signal, onProgress } = content;
  const transport: Transport = (address, request) =>
    send(address, request, onProgress);
  return apiFetch("/api/uploads/{uploadId}/content", {
    method: "PUT",
    ids: { uploadId },
    raw: file,
    signal,
    // Only the start of an import counts as an action of the user.
    userAction: false,
    transport,
  });
}

/** False also for an upload that the service has deleted. */
export async function hasArrived(
  uploadId: string,
  signal: AbortSignal,
): Promise<boolean> {
  const upload: unknown = await callInTime("GET", (limit) =>
    apiFetch("/api/uploads/{uploadId}", {
      ids: { uploadId },
      signal: AbortSignal.any([limit, signal]),
      userAction: false,
    }),
  ).catch((fault: unknown) => {
    if (fault instanceof ApiFault && fault.code === "not_found") return null;
    throw fault;
  });
  return (
    typeof upload === "object" &&
    upload !== null &&
    "readingState" in upload &&
    upload.readingState !== "RECEIVING"
  );
}
