import { ApiFault, NO_CONNECTION } from "../api/apiError";
import { apiFetch } from "../api/apiFetch";
import { callInTime } from "../api/callLimit";
import { watchLockedPage } from "./lockedPage";

// Whose files wait in this page (part 08, section 3.5). All tabs have one login, so another person can log
// in and unlock in another tab. The files must never go into the vault of this person.

/** The mark is only here in the memory. It says nothing about the person. */
let owner: string | undefined;
/** Undefined: nobody has asked since the last lock or unlock. All files share one question. */
let question: Promise<boolean> | undefined;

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

/** Before each try to send. Throws `OtherLogin`, or "network" if there was no good answer. */
export async function requireOwner(): Promise<void> {
  let asked: Promise<boolean> | undefined;
  let isOwner = false;
  // An answer from before the last unlock can be the one of the old login.
  while (asked === undefined || asked !== question) {
    asked = question ??= isStillOwner();
    isOwner = await asked;
  }
  if (!isOwner) throw new OtherLogin();
}

watchLockedPage(() => {
  question = undefined;
});
