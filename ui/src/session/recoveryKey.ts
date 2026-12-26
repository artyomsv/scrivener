import { sendUnlockKey } from "./unlockKey";
import {
  hasWrongCharacter,
  makeUnlockSecret,
  writeQrText,
  writeSecretText,
} from "./unlockSecret";
import {
  type CheckStarter,
  sendSecretText,
  type StartedCheck,
  type VaultCodeResult,
  type VaultCodeUse,
} from "./vaultCode";

/** What the person does with a typed key, as for a vault code. */
export type RecoveryKeyUse = Exclude<VaultCodeUse, "SAVE">;

/** What stands on the paper (part 01, section 7.1). */
export interface PaperKey {
  /** 8 groups and the check group, with "-" between them. */
  words: string;
  qr: string;
}

/**
 * Makes a recovery key, and gives its text only after the vault has taken the unlock key. So no paper
 * with a key exists that the vault does not know. Only after the user pressed "Show my recovery key".
 */
export async function makeRecoveryKey(
  keyNumber: number | null,
  startCheck: () => Promise<StartedCheck>,
): Promise<PaperKey> {
  const secret = makeUnlockSecret();
  try {
    const words = await writeSecretText(secret, "RECOVERY_KEY");
    const qr = await writeQrText(secret, keyNumber);
    const { checkId, vaultId } = await startCheck();
    await sendUnlockKey(secret, { checkId, vaultId, kind: "RECOVERY_KEY" });
    return { words, qr };
  } finally {
    secret.fill(0);
  }
}

/**
 * Tests the key that a person typed from the paper, one text for each field. The number of a wrong group
 * is the one of its field, also if a field before it is not full. Never throws.
 *
 * @param use TEST: only a recovery key fits. UNLOCK: a vault code in these fields works too
 */
export async function sendRecoveryKey(
  groups: readonly string[],
  use: RecoveryKeyUse,
  startCheck: CheckStarter,
): Promise<VaultCodeResult> {
  const wrong = groups.findIndex(hasWrongCharacter);
  if (wrong >= 0) {
    return { problem: { mistake: "WRONG_CHARACTER", group: wrong + 1 } };
  }
  const result = await sendSecretText(
    groups.join(""),
    use === "TEST" ? ["RECOVERY_KEY"] : ["RECOVERY_KEY", "VAULT_CODE"],
    startCheck,
  );
  // 4 characters are missing, but in another field.
  return result.problem?.mistake === "NO_CHECK_GROUP" && groups.at(-1) !== ""
    ? { problem: { mistake: "TOO_SHORT", characters: 4 } }
    : result;
}
