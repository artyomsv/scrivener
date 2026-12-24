/** All that the app keeps of an error. Its message can hold content (part 08, section 2.5). */
export interface ErrorTrace {
  /** The class of the error, for example "TypeError". */
  name: string;
  /** The call that failed, if the error came from the server. */
  requestId: string | undefined;
}

const CLASS_NAME = /^[A-Z][A-Za-z]{2,40}$/;
const REQUEST_ID = /^[\da-f-]{36}$/;

export function traceOf(error: unknown): ErrorTrace {
  const isError = error instanceof Error;
  const requestId =
    isError && "requestId" in error ? error.requestId : undefined;
  return {
    name: isError && CLASS_NAME.test(error.name) ? error.name : "Error",
    requestId:
      typeof requestId === "string" && REQUEST_ID.test(requestId)
        ? requestId
        : undefined,
  };
}
