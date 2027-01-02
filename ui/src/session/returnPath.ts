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

/** For the welcome page. It stays until the service says more, or until the welcome page has read it. */
export function keepDeletionEnd(end: DeletionEnd): void {
  try {
    sessionStorage.setItem(DELETION_KEY, end);
  } catch {
    // Then the welcome page only says that the login ended.
  }
}

/** Null for a text that is not in the list. */
export function readDeletionEnd(): DeletionEnd | null {
  try {
    const stored = sessionStorage.getItem(DELETION_KEY);
    return DELETION_ENDS.find((end) => end === stored) ?? null;
  } catch {
    return null;
  }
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
