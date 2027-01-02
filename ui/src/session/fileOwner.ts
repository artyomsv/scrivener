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
  /** The mark of the owner. Undefined: the browser has another login now. */
  ownerMark: Promise<string | undefined>;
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

async function askForOwner(): Promise<string | undefined> {
  try {
    const { loginMark } = await callInTime("GET", (signal) =>
      apiFetch("/api/me", { signal, userAction: false }),
    );
    // Without a mark nobody knows it, so it counts as another login.
    return loginMark === owner ? loginMark : undefined;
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
 * Before each announcement. Throws `OtherLogin`, or "network" if no good answer came in time. The login can
 * still change after it, so the announcement carries this mark, and the service compares it.
 */
export async function requireOwner(signal?: AbortSignal): Promise<string> {
  for (let oldAnswers = 0; oldAnswers < MOST_OLD_ANSWERS;) {
    signal?.throwIfAborted();
    if (question === undefined || !isFresh(question)) {
      question = { askedAt: Date.now(), ownerMark: askForOwner() };
    }
    const asked = question;
    const ownerMark = await asked.ownerMark;
    // An answer from before the last unlock can be the one of the old login.
    if (asked !== question) continue;
    if (ownerMark === undefined) throw new OtherLogin();
    // The tab can have slept during the call.
    if (isFresh(asked)) return ownerMark;
    oldAnswers += 1;
  }
  throw new ApiFault(NO_CONNECTION, "GET");
}

watchLockedPage(() => {
  question = undefined;
});
