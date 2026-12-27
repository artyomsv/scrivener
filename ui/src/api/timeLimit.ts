import { ApiFault, type Method, NO_CONNECTION } from "./apiError";

/** Then the page says that the server does not answer. */
const LIMIT_MILLISECONDS = 10_000;

/**
 * For a call that a person waits for. Throws "network" when the time is over: nobody knows then if the
 * server did the work. A call that a lock stopped still gives its AbortError.
 */
export async function withTimeLimit<Result>(
  method: Method,
  call: (signal: AbortSignal) => Promise<Result>,
): Promise<Result> {
  const limit = new AbortController();
  const timer = setTimeout(() => {
    limit.abort();
  }, LIMIT_MILLISECONDS);
  try {
    return await call(limit.signal);
  } catch (fault) {
    if (!limit.signal.aborted) throw fault;
    throw new ApiFault(NO_CONNECTION, method);
  } finally {
    clearTimeout(timer);
  }
}
