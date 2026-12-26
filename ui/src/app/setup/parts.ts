/**
 * What the set-up shows after step 1.
 *
 * HIDDEN: no code yet. SHOWN: the code is on the page. AGAIN: a code was shown, and it is gone. CHECK: the
 * code is saved and not tested. ENDED: the vault closed before the test.
 *
 * With a tested code: CONTINUE: the user comes back and opens the vault. KEY_ENDED: the same, because the
 * vault closed. KEY_HIDDEN: no recovery key yet. KEY_SHOWN: the key is on the page. KEY_CHECK: its test.
 * WARNING: the vault is ready, and the last sentence is on the page.
 */
export type SetupPart =
  | "HIDDEN"
  | "SHOWN"
  | "AGAIN"
  | "CHECK"
  | "ENDED"
  | "CONTINUE"
  | "KEY_ENDED"
  | "KEY_HIDDEN"
  | "KEY_SHOWN"
  | "KEY_CHECK"
  | "WARNING";

/** Where the page goes on when the user leaves it with a code or a key on it. */
export const AFTER_LEAVING: Readonly<Partial<Record<SetupPart, SetupPart>>> = {
  SHOWN: "AGAIN",
  KEY_SHOWN: "CONTINUE",
  // The person can have typed a part of it.
  KEY_CHECK: "CONTINUE",
};
