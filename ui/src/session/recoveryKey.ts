import { sendUnlockKey } from "./unlockKey";
import { makeUnlockSecret, writeQrText, writeSecretText } from "./unlockSecret";
import type { StartedCheck } from "./vaultCode";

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
