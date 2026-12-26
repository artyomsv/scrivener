import { ApiFault } from "../api/apiError";

/** Then the page says that the server did not answer. */
const LIMIT_MILLISECONDS = 10_000;

/** For a POST that a person waits for. Without an answer in time, it is the fault of a lost connection. */
export async function callInTime<Result>(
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
    throw new ApiFault({ status: 0, code: "network" }, "POST");
  } finally {
    clearTimeout(timer);
  }
}
