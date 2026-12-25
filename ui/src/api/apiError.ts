export interface FieldError {
  name: string;
  code: string;
}

export interface ApiError {
  /** 0: no connection. */
  status: number;
  /** A code of README 11.2, or "network". A newer server can send one that nobody here knows. */
  code: string;
  requestId?: string | undefined;
  retryAfterSeconds?: number | undefined;
  fields?: readonly FieldError[] | undefined;
}

export type Method = "GET" | "POST" | "PUT" | "PATCH" | "DELETE";

/** What apiFetch throws. Its message never holds a text of the server or of the user. */
export class ApiFault extends Error implements ApiError {
  override readonly name = "ApiFault";
  readonly status: number;
  readonly code: string;
  readonly requestId: string | undefined;
  readonly retryAfterSeconds: number | undefined;
  readonly fields: readonly FieldError[] | undefined;
  readonly method: Method;

  constructor(error: ApiError, method: Method) {
    super("The call was not successful");
    this.status = error.status;
    this.code = error.code;
    this.requestId = error.requestId;
    this.retryAfterSeconds = error.retryAfterSeconds;
    this.fields = error.fields;
    this.method = method;
  }
}

export const NO_CONNECTION: ApiError = { status: 0, code: "network" };

/** Answers of web itself or of Quarkus have no JSON body (part 08, section 14.7). */
const CODES_WITHOUT_BODY: ReadonlyMap<number, string> = new Map([
  [413, "file_too_large"],
  [429, "too_many_requests"],
  [502, "service_unavailable"],
  [503, "service_unavailable"],
  [504, "service_unavailable"],
]);

const REQUEST_ID = /^[\da-f]{8}(?:-[\da-f]{4}){3}-[\da-f]{12}$/;

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === "object" && value !== null;
}

export function hasMediaType(response: Response, type: string): boolean {
  const header = response.headers.get("Content-Type") ?? "";
  return header.split(";")[0]?.trim().toLowerCase() === type;
}

async function problemOf(response: Response): Promise<Record<string, unknown>> {
  const text = await response.text();
  if (!hasMediaType(response, "application/problem+json")) return {};
  try {
    const body: unknown = JSON.parse(text);
    return isRecord(body) ? body : {};
  } catch {
    // The error of JSON.parse quotes the text.
    return {};
  }
}

function codeOf(status: number, code: unknown): string {
  // 499 comes from Quarkus.
  if (status === 401 || status === 499) return "login_required";
  if (typeof code === "string") return code;
  return CODES_WITHOUT_BODY.get(status) ?? "internal_error";
}

/** The page shows the ID, so any other text is dropped. */
export function requestIdOf(...values: unknown[]): string | undefined {
  return values.find(
    (value): value is string =>
      typeof value === "string" && REQUEST_ID.test(value),
  );
}

function secondsOf(header: string | null): number | undefined {
  return header !== null && /^\d{1,6}$/.test(header)
    ? Number(header)
    : undefined;
}

function fieldsOf(fields: unknown): FieldError[] | undefined {
  if (!Array.isArray(fields)) return undefined;
  return fields.flatMap((field: unknown) =>
    isRecord(field) &&
    typeof field["name"] === "string" &&
    typeof field["code"] === "string"
      ? [{ name: field["name"], code: field["code"] }]
      : [],
  );
}

/** Reads the answer of a refused call (README, section 11.1). */
export async function readError(response: Response): Promise<ApiError> {
  const { status, headers } = response;
  const problem = await problemOf(response);
  return {
    status,
    code: codeOf(status, problem["code"]),
    requestId: requestIdOf(problem["requestId"], headers.get("X-Request-Id")),
    retryAfterSeconds: secondsOf(headers.get("Retry-After")),
    fields: fieldsOf(problem["fields"]),
  };
}
