import type { QueryClient } from "@tanstack/react-query";
import { type LockedPage, lockedPage } from "../session/lockedPage";
import { meQuery } from "./startQueries";

/**
 * So long after the "yes" to an unlock, the page can stay without the ends of the new session (part 08,
 * section 4). Only then it can show content after the end that it knows.
 */
const LONGEST_WAIT = 5_000_000;

interface NewSession {
  /** Each lock puts another object in its place, also a lock from another tab. */
  page: LockedPage;
  /** So many answers of GET /api/me were there before. */
  answers: number;
  device: number;
  running: number;
}

let made: NewSession | undefined;

function answersOf(client: QueryClient): number {
  return client.getQueryState(meQuery.queryKey)?.dataUpdateCount ?? 0;
}

/** The service has opened the vault for this page. Call it after the lock of the page has ended. */
export function noteNewSession(client: QueryClient): void {
  made = {
    page: lockedPage(),
    answers: answersOf(client),
    device: Date.now(),
    running: performance.now(),
  };
}

/**
 * So many milliseconds the page still waits for the ends of the session that it has made. 0 without a new
 * session, after an answer of GET /api/me, after a lock and after the longest wait.
 */
export function newSessionWait(client: QueryClient): number {
  if (made === undefined) return 0;
  // Not serverNow(): an answer can set that clock back. The longer one of both is right after a sleep and
  // when somebody sets the clock of the device back.
  const passed = Math.max(
    Date.now() - made.device,
    performance.now() - made.running,
  );
  const isOver =
    passed >= LONGEST_WAIT ||
    made.page !== lockedPage() ||
    made.answers !== answersOf(client);
  if (!isOver) return LONGEST_WAIT - passed;
  // For good: a clock that jumps back must not start it again.
  made = undefined;
  return 0;
}
