import { ApiFault, NO_CONNECTION } from "../api/apiError";
import { apiFetch } from "../api/apiFetch";
import { callInTime } from "../api/callLimit";
import { watchLockedPage } from "./lockedPage";

// Whose files wait in this page (part 08, section 3.5). All tabs have one login, so another person can log
// in and unlock in another tab. The files must never go into the vault of this person.

/** The mark is only here in the memory. It says nothing about the person. */
let owner: string | undefined;

/**
 * How long an answer counts. A tab that sleeps can wake up with its timers first and the message of another
 * unlock later, so an older answer can be the one of the login before.
 */
const FRESH_MILLISECONDS = 5000;
/** On a slow line each answer can be too old. Then the page says it, and the pause gives the line some air. */
const MOST_OLD_ANSWERS = 3;

interface Question {
  askedAt: number;
  isOwner: Promise<boolean>;
}

/** Undefined: nobody has asked since the last lock or unlock. Files that start together share one question. */
let question: Question | undefined;

/** The files belong to another login than the one of this browser now. */
export class OtherLogin extends Error {
  override readonly name = "OtherLogin";
}

/** False if the files that wait already are of another login. Two missing marks are not the same login. */
export function takeOwner(loginMark: string | undefined): boolean {
  const isSame = loginMark !== undefined && owner === loginMark;
  if (!isSame) question = undefined;
  owner = loginMark;
  return isSame;
}

async function isStillOwner(): Promise<boolean> {
  try {
    const { loginMark } = await callInTime("GET", (signal) =>
      apiFetch("/api/me", { signal, userAction: false }),
    );
    // Without a mark nobody knows it, so it counts as another login.
    return loginMark !== undefined && loginMark === owner;
  } catch {
    // No file is refused because of this question. It comes again with the next try.
    question = undefined;
    throw new ApiFault(NO_CONNECTION, "GET");
  }
}

function isFresh({ askedAt }: Question): boolean {
  const age = Date.now() - askedAt;
  // Below 0: somebody has moved the clock of the device.
  return age >= 0 && age < FRESH_MILLISECONDS;
}

/**
 * Before each announcement. Throws `OtherLogin`, or "network" if no good answer came in time. A small gap
 * stays after it, and only the service can close it (artyomsv/scrivener#1294).
 */
export async function requireOwner(signal?: AbortSignal): Promise<void> {
  for (let oldAnswers = 0; oldAnswers < MOST_OLD_ANSWERS;) {
    signal?.throwIfAborted();
    if (question === undefined || !isFresh(question)) {
      question = { askedAt: Date.now(), isOwner: isStillOwner() };
    }
    const asked = question;
    const isOwner = await asked.isOwner;
    // An answer from before the last unlock can be the one of the old login.
    if (asked !== question) continue;
    if (!isOwner) throw new OtherLogin();
    // The tab can have slept during the call.
    if (isFresh(asked)) return;
    oldAnswers += 1;
  }
  throw new ApiFault(NO_CONNECTION, "GET");
}

watchLockedPage(() => {
  question = undefined;
});
