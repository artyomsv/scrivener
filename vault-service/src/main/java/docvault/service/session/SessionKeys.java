package docvault.service.session;

import docvault.crypto.KeyBytes;
import docvault.crypto.LockContext;
import docvault.crypto.NotOpened;
import docvault.crypto.Suite1;
import java.util.Arrays;
import java.util.Optional;

/** The vault key in the row of a session. Only the cookie of the session opens it. */
final class SessionKeys {

    private static final Suite1 SUITE = new Suite1();

    private SessionKeys() {}

    /** Empty when the row is not that of the cookie, or when somebody changed it. */
    static Optional<KeyBytes> open(
            KeyBytes sessionSecret, byte[] lockedVaultKey, LockContext.Session bound) {
        byte[] opened;
        try (KeyBytes lockKey = SUITE.sessionLockKey(sessionSecret)) {
            opened = SUITE.open(lockKey, lockedVaultKey, bound);
        } catch (NotOpened e) {
            return Optional.empty();
        }
        try {
            return Optional.of(KeyBytes.copyOf(opened));
        } finally {
            Arrays.fill(opened, (byte) 0);
        }
    }

    static byte[] lock(KeyBytes sessionSecret, KeyBytes vaultKey, LockContext.Session bound) {
        byte[] copy = vaultKey.copy();
        try (KeyBytes lockKey = SUITE.sessionLockKey(sessionSecret)) {
            return SUITE.lock(lockKey, copy, bound);
        } finally {
            Arrays.fill(copy, (byte) 0);
        }
    }
}
