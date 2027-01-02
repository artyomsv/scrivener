import type { Answer } from "./answer";
import {
  type ApiError,
  ApiFault,
  hasMediaType,
  type Method,
  NO_CONNECTION,
  readError,
  requestIdOf,
} from "./apiError";
import { READS } from "./queryKeys";
import { react } from "./reactions";
import { noteServerTime } from "./serverClock";
import { openPeriod } from "./sessionPort";

/** As the specification writes it, with the names of the IDs: "/api/documents/{documentId}". */
export type ApiPath = `/api/${string}`;

/** What goes to the server. */
export interface CallRequest {
  method: Method;
  headers: Headers;
  body: string | Uint8Array<ArrayBuffer> | Blob | null;
  signal: AbortSignal;
}

/** Rejects if there was no answer. */
export type Transport = (
  address: string,
  request: CallRequest,
) => Promise<Response>;

export interface CallOptions<Name extends Method = Method> {
  method?: Name;
  /** A value for each name in the path. */
  ids?: Readonly<Record<string, string | number>>;
  /** Only offset, limit, after, active and confirm (part 03, section 1). Never a text of a user. */
  query?: Readonly<Record<string, string | number | boolean>>;
  json?: unknown;
  raw?: Uint8Array<ArrayBuffer> | Blob;
  signal?: AbortSignal;
  /** True only if a click, a key or a drop started the call. No default: the caller must decide. */
  userAction: boolean;
  /** The passed fresh check for exactly this call. */
  checkId?: string;
  /**
   * The caller handles this code itself, so the central reaction does not run for it. Only two callers may use
   * it. The activity call (part 08, section 4) locks the page too, but it does not open the unlock page, and in
   * the set-up the page asks first. The deletion of the account first notes that nothing was done, and then it
   * starts the same reaction (app/account/openEnd.ts).
   */
  ownCode?: string;
  /** Needed for creating POST calls. Made once per form opening, not per click. */
  idempotencyKey?: string;
  /** `loginMark` of `Me`: the login that the files in the body are of. The service refuses each other one. */
  loginMark?: string;
  /** Instead of fetch, which gives no progress for a body. Only api/upload.ts needs it. */
  transport?: Transport;
}

interface Outcome {
  answer?: unknown;
  error?: ApiError;
}

export function addressOf(
  path: ApiPath,
  options: Pick<CallOptions, "ids" | "query">,
): string {
  const { ids = {}, query = {} } = options;
  const filled = path.replaceAll(/\{(\w+)\}/g, (_place, name: string) => {
    const id = ids[name];
    if (id === undefined) throw new TypeError(`The path needs ${name}`);
    return encodeURIComponent(id);
  });
  const parameters = new URLSearchParams(
    Object.entries(query).map(([name, value]) => [name, String(value)]),
  ).toString();
  return parameters === "" ? filled : `${filled}?${parameters}`;
}

function headersOf(method: Method, options: CallOptions): Headers {
  const { json, raw, userAction, checkId, idempotencyKey, loginMark } = options;
  // With this header, Quarkus answers 499 and does not send the call to the login.
  const headers = new Headers({ "X-Requested-With": "JavaScript" });
  if (method !== "GET") headers.set("X-Docvault-Request", "1");
  if (userAction) headers.set("X-Docvault-Activity", "user");
  if (checkId !== undefined) headers.set("X-Docvault-Check", checkId);
  if (idempotencyKey !== undefined) {
    headers.set("Idempotency-Key", idempotencyKey);
  }
  if (loginMark !== undefined) headers.set("X-Docvault-Login", loginMark);
  if (json !== undefined) headers.set("Content-Type", "application/json");
  if (raw !== undefined) {
    headers.set("Content-Type", "application/octet-stream");
  }
  return headers;
}

function isOpenedRead(method: Method, path: ApiPath): boolean {
  const reads: Readonly<Partial<Record<string, readonly string[]>>> = READS;
  return method === "GET" && reads[path]?.[0] === "open";
}

/** The body as it is. A file that ends too early rejects, and then nothing of it is kept. */
async function readFile(response: Response): Promise<Outcome> {
  noteServerTime(response.headers.get("Date"));
  if (!response.ok) return { error: await readError(response) };
  return { answer: await response.blob() };
}

async function readAnswer(response: Response): Promise<Outcome> {
  noteServerTime(response.headers.get("Date"));
  if (!response.ok) return { error: await readError(response) };
  const text = await response.text();
  if (response.status === 204) return {};
  try {
    if (hasMediaType(response, "application/json")) {
      return { answer: JSON.parse(text) };
    }
  } catch {
    // The error of JSON.parse quotes the text.
  }
  const requestId = requestIdOf(response.headers.get("X-Request-Id"));
  return {
    error: { status: response.status, code: "internal_error", requestId },
  };
}

/**
 * The only way to the server (part 08, section 3.3). Throws an ApiFault, or an AbortError if the call
 * was stopped or the vault was locked while it ran.
 *
 * The answer has the type of the OpenAPI file for this path and this method, and nobody checks its
 * body: the UI and the service always come from the same build (part 03, section 16).
 */
export async function apiFetch<
  Path extends ApiPath,
  Name extends Method = "GET",
>(path: Path, options: CallOptions<Name>): Promise<Answer<Path, Name>> {
  return (await call(path, options, readAnswer)) as Answer<Path, Name>;
}

/**
 * A file of the vault, for a download (part 08, section 3.6). It is only in the memory of the page. The
 * same rules as for apiFetch.
 */
export async function apiFile(
  path: ApiPath,
  options: CallOptions<"GET">,
): Promise<Blob> {
  return (await call(path, options, readFile)) as Blob;
}

async function call(
  path: ApiPath,
  options: CallOptions,
  read: (response: Response) => Promise<Outcome>,
): Promise<unknown> {
  const method: Method = options.method ?? "GET";
  const period = openPeriod();
  const signal =
    options.signal === undefined
      ? period.signal
      : AbortSignal.any([period.signal, options.signal]);
  const body =
    options.json === undefined ? options.raw : JSON.stringify(options.json);
  const request = {
    method,
    headers: headersOf(method, options),
    body: body ?? null,
    signal,
    cache: "no-store",
    credentials: "same-origin",
    redirect: "error",
  } satisfies RequestInit;
  const transport: Transport = options.transport ?? fetch;

  if (period.mayRead !== undefined && isOpenedRead(method, path)) {
    await period.mayRead;
  }
  const { answer, error } = await transport(addressOf(path, options), request)
    .then(read)
    .catch((): Outcome => ({ error: NO_CONNECTION }));

  // Also an error of an old period: it must not lock the vault that is open now.
  if (signal.aborted || openPeriod().number !== period.number) {
    throw new DOMException("The call was stopped", "AbortError");
  }
  if (error === undefined) return answer;
  if (error.code !== options.ownCode) react(error);
  throw new ApiFault(error, method);
}
