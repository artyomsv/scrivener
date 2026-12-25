package docvault.crypto;

import java.util.Arrays;
import java.util.UUID;

/**
 * One method for each HKDF label that the server uses (part 01, section 4.1). The unlock key is
 * made in the browser, so its derivation is only in the tests.
 */
final class Derivations {

    private Derivations() {}

    /** The input of {@code DeriveKeyPair}. It is used for nothing else (section 3, rule 2). */
    static KeyBytes methodKeyPairInput(KeyBytes unlockKey, UUID vaultId, UUID methodId) {
        return key(unlockKey, Encoding.of(Label.METHOD_KEY_PAIR).id(vaultId).id(methodId));
    }

    /** The key of the check value of the method list. */
    static KeyBytes methodListKey(KeyBytes vaultKey, UUID vaultId, int epoch) {
        return key(vaultKey, Encoding.of(Label.METHOD_LIST).id(vaultId).integer(epoch));
    }

    /** The name of the session row. It is no key, so it may stand in the database. */
    static byte[] sessionLookupId(KeyBytes sessionSecret) {
        return derive(sessionSecret, Encoding.of(Label.SESSION_LOOKUP));
    }

    /** The key that locks the copy of the vault key in the session row. */
    static KeyBytes sessionLockKey(KeyBytes sessionSecret) {
        return key(sessionSecret, Encoding.of(Label.SESSION_LOCK));
    }

    /** The key of the result document of one attempt. */
    static KeyBytes resultKey(KeyBytes resultSecret, UUID jobId, int attempt) {
        return answerKey(resultSecret, jobId, attempt, "RESULT");
    }

    /** The key of the output streams of one attempt. */
    static KeyBytes outputKey(KeyBytes resultSecret, UUID jobId, int attempt) {
        return answerKey(resultSecret, jobId, attempt, "OUTPUT");
    }

    private static KeyBytes answerKey(KeyBytes resultSecret, UUID jobId, int attempt, String use) {
        return key(
                resultSecret, Encoding.of(Label.RESULT_KEY).id(jobId).integer(attempt).text(use));
    }

    private static KeyBytes key(KeyBytes input, Encoding info) {
        byte[] output = derive(input, info);
        try {
            return KeyBytes.copyOf(output);
        } finally {
            Arrays.fill(output, (byte) 0);
        }
    }

    private static byte[] derive(KeyBytes input, Encoding info) {
        byte[] copy = input.copy();
        try {
            return Hkdf.derive(copy, info.toBytes());
        } finally {
            Arrays.fill(copy, (byte) 0);
        }
    }
}
