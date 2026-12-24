package docvault.sandbox;

import java.util.Arrays;

/**
 * The secrets of one unit: job token, key and certificate of the gateway as a PKCS12 file, and the
 * password of this file.
 *
 * <p>The object takes the arrays of its maker and gives out the same arrays, not copies: {@link
 * #clear} could not reach a copy. It is a class and not a record, because a record shows its
 * values.
 */
public final class UnitSecrets {

    private final char[] jobToken;
    private final byte[] keyStore;
    private final char[] keyStorePassword;
    private boolean cleared;

    public UnitSecrets(char[] jobToken, byte[] keyStore, char[] keyStorePassword) {
        this.jobToken = jobToken;
        this.keyStore = keyStore;
        this.keyStorePassword = keyStorePassword;
    }

    public synchronized char[] jobToken() {
        requireNotCleared();
        return jobToken;
    }

    public synchronized byte[] keyStore() {
        requireNotCleared();
        return keyStore;
    }

    public synchronized char[] keyStorePassword() {
        requireNotCleared();
        return keyStorePassword;
    }

    /** Overwrites all values. Can be repeated. */
    public synchronized void clear() {
        Arrays.fill(jobToken, '\0');
        Arrays.fill(keyStore, (byte) 0);
        Arrays.fill(keyStorePassword, '\0');
        cleared = true;
    }

    public synchronized boolean isCleared() {
        return cleared;
    }

    @Override
    public String toString() {
        return "UnitSecrets[jobToken, keyStore, keyStorePassword]";
    }

    /** Zeros must not go into a unit as if they were a token. */
    private void requireNotCleared() {
        if (cleared) {
            throw new IllegalStateException("The secrets are cleared");
        }
    }
}
