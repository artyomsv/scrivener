import { ApiFault, type Method, NO_CONNECTION } from "./apiError";

/** For a call that somebody waits for. After it, the page counts the server as away. */
const LIMIT_MILLISECONDS = 100_000;

/**
 * Without an answer in time, the call has the fault of a lost connection. A call that another signal has
 * stopped keeps its AbortError.
 */
export async function callInTime<Result>(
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
