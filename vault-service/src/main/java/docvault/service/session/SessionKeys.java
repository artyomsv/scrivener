package docvault.service.session;

import docvault.crypto.KeyBytes;
import docvault.crypto.LockContext;
import docvault.crypto.Suite1;
import java.util.Arrays;

/** Locks the vault key for the row of a session, so that only its cookie opens it. */
final class SessionKeys {

    private static final Suite1 SUITE = new Suite1();

    private SessionKeys() {}

    static byte[] lock(KeyBytes sessionSecret, KeyBytes vaultKey, LockContext.Session bound) {
        byte[] copy = vaultKey.copy();
        try (KeyBytes lockKey = SUITE.sessionLockKey(sessionSecret)) {
            return SUITE.lock(lockKey, copy, bound);
        } finally {
            Arrays.fill(copy, (byte) 0);
        }
    }
}
