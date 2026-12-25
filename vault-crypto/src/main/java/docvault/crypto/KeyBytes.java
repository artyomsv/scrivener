package docvault.crypto;

import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;

/**
 * The only holder of key bytes (part 01, section 19). It has no {@code equals} and no
 * serialisation, and no text of it shows a key byte. {@link #close()} overwrites the bytes.
 *
 * <p>Several threads may use one key. A thread works with its own copy, so a key that is closed at
 * the same time is never half overwritten in the middle of a use.
 */
public final class KeyBytes implements AutoCloseable {

    static final int SIZE = 32;

    private static final SecureRandom RANDOM = new SecureRandom();

    private final byte[] bytes;

    private boolean closed;

    /** Takes the array itself, so nobody else may keep it. */
    private KeyBytes(byte[] bytes) {
        this.bytes = bytes;
    }

    /** A new random key. */
    public static KeyBytes random() {
        byte[] fresh = new byte[SIZE];
        RANDOM.nextBytes(fresh);
        return new KeyBytes(fresh);
    }

    /** A key with a copy of these 32 bytes. The caller overwrites its own array. */
    public static KeyBytes copyOf(byte[] key) {
        if (key.length != SIZE) {
            throw new IllegalArgumentException(
                    "A key has " + SIZE + " bytes and not " + key.length);
        }
        return new KeyBytes(key.clone());
    }

    /** A new array with the key. The caller overwrites it after the use. */
    public synchronized byte[] copy() {
        if (closed) {
            throw new IllegalStateException("The key is closed");
        }
        return bytes.clone();
    }

    /** Compares in constant time. */
    public boolean isSameAs(KeyBytes other) {
        byte[] mine = copy();
        try {
            byte[] theirs = other.copy();
            try {
                return MessageDigest.isEqual(mine, theirs);
            } finally {
                Arrays.fill(theirs, (byte) 0);
            }
        } finally {
            Arrays.fill(mine, (byte) 0);
        }
    }

    /** Overwrites the key. Each later use is refused. */
    @Override
    public synchronized void close() {
        Arrays.fill(bytes, (byte) 0);
        closed = true;
    }

    @Override
    public String toString() {
        return "KeyBytes[" + SIZE + "]";
    }
}
