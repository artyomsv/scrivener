import { sendUnlockKey } from "./unlockKey";
import {
  makeUnlockSecret,
  readSecretText,
  type SecretKind,
  type SecretMistake,
  writeSecretText,
} from "./unlockSecret";

// The way of a vault code from the text to the server (part 01, sections 7.2 and 8.2). Only the unlock
// key travels. JavaScript cannot overwrite a text, so the texts here stay in memory until the browser
// removes them. The bytes are overwritten.

/**
 * SAVE: a new code. TEST: only the vault code fits, for the check of a new code and for the way back into
 * the set-up. UNLOCK: an unlock or a fresh check.
 */
export type VaultCodeUse = "SAVE" | "TEST" | "UNLOCK";

interface UseRules {
  /** The browser and the password app read it. */
  autoComplete: "new-password" | "current-password";
  /** Keys of the translation files. */
  label: string;
  help: string;
  /** A recovery key in this field works too. */
  isEitherKind: boolean;
}

/** All that a test by hand with a password app can still change (part 10, section 19.1) is here. */
export const VAULT_CODE_USES: Readonly<Record<VaultCodeUse, UseRules>> = {
  SAVE: {
    autoComplete: "new-password",
    label: "vault_code.new_code",
    help: "vault_code.save_help",
    isEitherKind: false,
  },
  TEST: {
    autoComplete: "current-password",
    label: "vault_code.code",
    help: "vault_code.fill_help",
    isEitherKind: false,
  },
  UNLOCK: {
    autoComplete: "current-password",
    label: "vault_code.code",
    help: "vault_code.fill_help",
    isEitherKind: true,
  },
};

/**
 * The password app keeps the code under this name. Not translated and the same everywhere, else the
 * app would not find the code again.
 */
export function vaultUserName(appName: string): string {
  return `${appName} vault`;
}

/** What the server says when a check starts. */
export interface StartedCheck {
  checkId: string;
  vaultId: string;
}

export type CheckStarter = (kind: SecretKind) => Promise<StartedCheck>;

/** A mistake is found before any request. A fault is what a call threw. */
export type VaultCodeProblem =
  | SecretMistake
  | { mistake: "OTHER_KIND" }
  | { mistake: "FAULT"; fault: unknown };

export type VaultCodeResult =
  | { problem: null; kind: SecretKind; answer: unknown }
  | { problem: VaultCodeProblem };

/** The text of a new vault code. Only after the user pressed "Show my vault code". */
export async function makeVaultCode(): Promise<string> {
  const secret = makeUnlockSecret();
  try {
    return await writeSecretText(secret, "VAULT_CODE");
  } finally {
    secret.fill(0);
  }
}

async function checkText(
  entered: string,
  kinds: readonly SecretKind[],
  startCheck: CheckStarter,
): Promise<VaultCodeResult> {
  const read = await readSecretText(entered);
  if (read.mistake !== null) return { problem: read };
  const { secret, kind } = read;
  try {
    if (!kinds.includes(kind)) {
      return { problem: { mistake: "OTHER_KIND" } };
    }
    const { checkId, vaultId } = await startCheck(kind);
    const answer = await sendUnlockKey(secret, { checkId, vaultId, kind });
    return { problem: null, kind, answer };
  } finally {
    secret.fill(0);
  }
}

/** Reads the text, starts the check and sends the unlock key. Never throws. */
export async function sendSecretText(
  entered: string,
  kinds: readonly SecretKind[],
  startCheck: CheckStarter,
): Promise<VaultCodeResult> {
  try {
    return await checkText(entered, kinds, startCheck);
  } catch (fault) {
    return { problem: { mistake: "FAULT", fault } };
  }
}

export function sendVaultCode(
  entered: string,
  use: VaultCodeUse,
  startCheck: CheckStarter,
): Promise<VaultCodeResult> {
  const { isEitherKind } = VAULT_CODE_USES[use];
  return sendSecretText(
    entered,
    isEitherKind ? ["VAULT_CODE", "RECOVERY_KEY"] : ["VAULT_CODE"],
    startCheck,
  );
}
