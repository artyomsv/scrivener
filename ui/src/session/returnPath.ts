import { serverNow } from "../api/serverClock";

// The only file in src that uses sessionStorage (part 08, section 2.2). It keeps the path that the user
// wanted before the login or the unlock. A person can write anything into the storage or into a link,
// so a path is used only if it is one of our own. It also keeps why the user is on the welcome page
// or on the unlock page, that the user asked for a new login, and that a deletion has no known end.

const KEY = "docvault.return";

const LOWER_CASE_UUID = /^[\da-f]{8}(?:-[\da-f]{4}){3}-[\da-f]{12}$/;

/** The whole path must fit. The pattern "/documents/:documentId" takes only a lower-case UUID as the ID. */
export function isPathOf(pattern: string, path: string): boolean {
  const given = path.split("/");
  const wanted = pattern.split("/");
  return (
    wanted.length === given.length &&
    wanted.every((part, index) => {
      const text = given[index] ?? "";
      return part.startsWith(":") ? LOWER_CASE_UUID.test(text) : text === part;
    })
  );
}

function isOneOf(patterns: readonly string[], path: string): boolean {
  return patterns.some((pattern) => isPathOf(pattern, path));
}

/** Keeps nothing for another path, and then the older one stays. */
export function keepReturnPath(
  path: string,
  patterns: readonly string[],
): void {
  if (!isOneOf(patterns, path)) return;
  try {
    sessionStorage.setItem(KEY, path);
  } catch {
    // Then the user starts at the home page.
  }
}

/** Gives the path once: it is deleted before anybody looks at it. */
export function takeReturnPath(patterns: readonly string[]): string | null {
  try {
    const path = sessionStorage.getItem(KEY);
    sessionStorage.removeItem(KEY);
    return path !== null && isOneOf(patterns, path) ? path : null;
  } catch {
    return null;
  }
}

/** Before a logout: the next user of this tab must not get the path of the user before. */
export function dropReturnPath(): void {
  dropNewLogin();
  try {
    sessionStorage.removeItem(KEY);
  } catch {
    // Nothing was stored.
  }
}

const LOGIN_KEY = "docvault.login";

/**
 * "ASKED": the page of the account sent the user to a new login. "AWAY": the login service did not answer, so
 * the old login is still there and the user has come back without a new one.
 */
const NEW_LOGINS = ["ASKED", "AWAY"] as const;

export type NewLogin = (typeof NEW_LOGINS)[number];

/** For the page of the account (part 08, section 12). It says nothing to the service. */
export function keepNewLogin(step: NewLogin): void {
  try {
    sessionStorage.setItem(LOGIN_KEY, step);
  } catch {
    // Then the page of the account starts from its beginning.
  }
}

/** Null for a text that is not in the list. It stays until dropNewLogin. */
export function readNewLogin(): NewLogin | null {
  try {
    const stored = sessionStorage.getItem(LOGIN_KEY);
    return NEW_LOGINS.find((step) => step === stored) ?? null;
  } catch {
    return null;
  }
}

export function dropNewLogin(): void {
  try {
    sessionStorage.removeItem(LOGIN_KEY);
  } catch {
    // Nothing was stored.
  }
}

const REASON_KEY = "docvault.reason";

const START_REASONS = ["LOGIN_ENDED", "LOGGED_OUT", "ACCOUNT_DELETED"] as const;

export type StartReason = (typeof START_REASONS)[number];

/**
 * For the next welcome page. The logout is a page load by way of Keycloak, so the memory of the app is
 * empty after it. Not in the address: else a foreign link could say "Your account is deleted."
 */
export function keepStartReason(reason: StartReason): void {
  try {
    sessionStorage.setItem(REASON_KEY, reason);
  } catch {
    // Then the welcome page gives no reason.
  }
}

/** Null for a text that is not in the list. It stays until dropStartReason. */
export function readStartReason(): StartReason | null {
  try {
    const stored = sessionStorage.getItem(REASON_KEY);
    return START_REASONS.find((reason) => reason === stored) ?? null;
  } catch {
    return null;
  }
}

export function dropStartReason(): void {
  try {
    sessionStorage.removeItem(REASON_KEY);
  } catch {
    // Nothing was stored.
  }
}

const DELETION_KEY = "docvault.deletion";

/**
 * "UNKNOWN": the page sent a deletion or a cancel, and it does not know how it ended. "RUNS": the service said
 * that the deletion runs. The login of a deleted account ends, and then nobody else can say why.
 */
const DELETION_ENDS = ["UNKNOWN", "RUNS"] as const;

export type DeletionEnd = (typeof DELETION_ENDS)[number];

interface DeletionNote {
  end: DeletionEnd;
  /** Milliseconds since 1970, by the clock of the server. */
  since: number;
  /** Of the login that it is about. */
  loginMark: string;
}

/**
 * A deletion with a key needs a check of this key that is not older than 2 minutes (L05). So after this time, a
 * request that was lost on its way cannot start it any more.
 */
const LATEST_START = 5 * 60_000;

/**
 * For the welcome page. It stays until the service says more, or until the welcome page has read it.
 *
 * @param loginMark the next person in this tab must not read of the account of this one. So without it, nothing
 *     is kept. The service sends it with each login
 */
export function keepDeletionEnd(
  end: DeletionEnd,
  loginMark: string | undefined,
): void {
  if (loginMark === undefined) return;
  try {
    const note = [end, serverNow(), loginMark].join(" ");
    sessionStorage.setItem(DELETION_KEY, note);
  } catch {
    // Then the welcome page only says that the login ended.
  }
}

/** The word, the time and the mark. Without a time or a mark, the note would never end. */
const DELETION_NOTE = /^([A-Z]+) (\d{1,15}) ([\w-]+)$/;

function readDeletionNote(): DeletionNote | null {
  try {
    const stored = sessionStorage.getItem(DELETION_KEY) ?? "";
    const [, word, since, loginMark] = DELETION_NOTE.exec(stored) ?? [];
    const end = DELETION_ENDS.find((each) => each === word);
    if (end === undefined || loginMark === undefined) return null;
    return { end, since: Number(since), loginMark };
  } catch {
    return null;
  }
}

/** Null for any other text. A time in the future counts: before the first answer, the device can be behind. */
export function readDeletionEnd(): DeletionEnd | null {
  return readDeletionNote()?.end ?? null;
}

/**
 * The service has just named this login. Then an older note can be about another person, or it has its end. A
 * deletion that runs never ends with an open account, so that note was wrong.
 */
export function dropOldDeletionEnd(
  loginMark: string,
  isClosing: boolean,
): void {
  const note = readDeletionNote();
  if (note === null) return;
  const isOther = note.loginMark !== loginMark;
  // Now the time of the server is known. One far in the future is not from this app.
  const isOld = Math.abs(serverNow() - note.since) > LATEST_START;
  const isOver = !isClosing && (note.end === "RUNS" || isOld);
  if (isOther || isOver) dropDeletionEnd();
}

export function dropDeletionEnd(): void {
  try {
    sessionStorage.removeItem(DELETION_KEY);
  } catch {
    // Nothing was stored.
  }
}

const LOCK_KEY = "docvault.lock";

const LOCK_REASONS = ["IDLE", "USER_LOCK"] as const;

/** Names of the reasons in the access log (part 02). */
export type LockReason = (typeof LOCK_REASONS)[number];

/** For the unlock page. */
export function keepLockReason(reason: LockReason): void {
  try {
    sessionStorage.setItem(LOCK_KEY, reason);
  } catch {
    // Then the unlock page gives no reason.
  }
}

/** Null for a text that is not in the list. It stays until dropLockReason. */
export function readLockReason(): LockReason | null {
  try {
    const stored = sessionStorage.getItem(LOCK_KEY);
    return LOCK_REASONS.find((reason) => reason === stored) ?? null;
  } catch {
    return null;
  }
}

export function dropLockReason(): void {
  try {
    sessionStorage.removeItem(LOCK_KEY);
  } catch {
    // Nothing was stored.
  }
}
