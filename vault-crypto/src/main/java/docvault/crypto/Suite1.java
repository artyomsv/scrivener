package docvault.crypto;

import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.util.Arrays;

/** Suite 1 of part 01, section 3. */
public final class Suite1 {

    /**
     * All record types are at their first version. The first type with a second version makes this
     * number a value of the caller, because part 02 owns the versions.
     */
    static final int FORMAT_VERSION = 1;

    static final int SUITE = 1;

    /** The format version and the suite. */
    private static final int HEAD_SIZE = 2;

    /** Larger content uses a stream. */
    private static final int MAX_CONTENT = 16 * 1024 * 1024;

    private static final int MAX_ENVELOPE =
            HEAD_SIZE + AesGcm.NONCE_SIZE + MAX_CONTENT + AesGcm.TAG_SIZE;

    /** The name of the session row in the database. */
    public byte[] sessionLookupId(KeyBytes sessionSecret) {
        return Derivations.sessionLookupId(sessionSecret);
    }

    /** The key for {@link LockContext.Session}. The caller closes it. */
    public KeyBytes sessionLockKey(KeyBytes sessionSecret) {
        return Derivations.sessionLockKey(sessionSecret);
    }

    /** The check value for the vault row, 32 bytes. */
    public byte[] methodListCheck(KeyBytes vaultKey, MethodList list) {
        return MethodListCheck.of(vaultKey, list);
    }

    /** Says if the stored check value belongs to this list. */
    public boolean isMethodListCheck(KeyBytes vaultKey, MethodList list, byte[] check) {
        return MethodListCheck.matches(vaultKey, list, check);
    }

    /** Locks max 16 MiB with a new random nonce. */
    public byte[] lock(KeyBytes key, byte[] content, LockContext context) {
        if (content.length > MAX_CONTENT) {
            throw new IllegalArgumentException(
                    "A locked value has max " + MAX_CONTENT + " bytes and not " + content.length);
        }
        byte[] body = AesGcm.lock(key, content, CheckData.of(context));
        return ByteBuffer.allocate(HEAD_SIZE + body.length)
                .put((byte) FORMAT_VERSION)
                .put((byte) SUITE)
                .put(body)
                .array();
    }

    /** Opens a value of {@link #lock}. The key and all values of the context must be the same. */
    public byte[] open(KeyBytes key, byte[] envelope, LockContext context) throws NotOpened {
        if (envelope.length < HEAD_SIZE || envelope.length > MAX_ENVELOPE) {
            throw new NotOpened(NotOpened.Reason.NOT_OPENED);
        }
        if (envelope[0] != FORMAT_VERSION || envelope[1] != SUITE) {
            throw new NotOpened(NotOpened.Reason.UNKNOWN_FORMAT);
        }
        byte[] body = Arrays.copyOfRange(envelope, HEAD_SIZE, envelope.length);
        try {
            return AesGcm.open(key, body, CheckData.of(context));
        } catch (GeneralSecurityException e) {
            throw new NotOpened(NotOpened.Reason.NOT_OPENED);
        }
    }
}
