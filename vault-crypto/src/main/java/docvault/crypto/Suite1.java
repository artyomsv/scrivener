package docvault.crypto;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.util.Arrays;
import java.util.UUID;

/** Suite 1 of part 01, section 3. */
public final class Suite1 {

    /**
     * All record types are at their first version. The first type with a second version makes this
     * number a value of the caller, because part 02 owns the versions.
     */
    static final int FORMAT_VERSION = 1;

    static final int SUITE = 1;

    /** The format version and the suite. */
    static final int HEAD_SIZE = 2;

    /** Larger content uses a stream. */
    private static final int MAX_CONTENT = 16 * 1024 * 1024;

    private static final int MAX_ENVELOPE =
            HEAD_SIZE + AesGcm.NONCE_SIZE + MAX_CONTENT + AesGcm.TAG_SIZE;

    /** The largest sealed value is a job packet. */
    private static final int MAX_SEALED_CONTENT = 4 * 1024 * 1024;

    private static final int MAX_SEALED = HEAD_SIZE + Hpke.OVERHEAD + MAX_SEALED_CONTENT;

    /** The name of the session row in the database. */
    public byte[] sessionLookupId(KeyBytes sessionSecret) {
        return Derivations.sessionLookupId(sessionSecret);
    }

    /** The key for {@link LockContext.Session}. The caller closes it. */
    public KeyBytes sessionLockKey(KeyBytes sessionSecret) {
        return Derivations.sessionLockKey(sessionSecret);
    }

    /** The key pair of an unlock method. The same unlock key always gives the same pair. */
    public SealKeyPair methodKeyPair(KeyBytes unlockKey, UUID vaultId, UUID methodId) {
        try (KeyBytes input = Derivations.methodKeyPairInput(unlockKey, vaultId, methodId)) {
            return DeriveKeyPair.of(input);
        }
    }

    /**
     * Locks content of any size while the caller writes it to the result. The caller must call
     * {@link LockingOutput#finish()} at the end. The memory does not grow with the content.
     */
    public LockingOutput lockStream(KeyBytes key, OutputStream target, LockContext context)
            throws IOException {
        return new LockingOutput(key, target, context);
    }

    /**
     * Opens a stream of {@link #lockStream} while the caller reads the result. The content is whole
     * only when {@link OpeningInput#isComplete()} is true.
     */
    public OpeningInput openStream(KeyBytes key, InputStream source, LockContext context)
            throws NotOpened, IOException {
        return new OpeningInput(key, source, context);
    }

    /**
     * The size of the locked stream for content of this size. It is known before the first byte.
     */
    public long lockedStreamSize(long contentSize) {
        return HEAD_SIZE + AesGcmStream.size(contentSize);
    }

    /** A new random key pair for one attempt of a job. The private key never leaves the sandbox. */
    public SealKeyPair newJobKeyPair() {
        KeyBytes privateKey = KeyBytes.random();
        return new SealKeyPair(privateKey, Hpke.publicKey(privateKey));
    }

    /** The key for {@link LockContext.Result} with the number 0. It is only for {@link #lock}. */
    public KeyBytes resultKey(KeyBytes resultSecret, UUID jobId, int attempt) {
        return Derivations.resultKey(resultSecret, jobId, attempt);
    }

    /**
     * The key for {@link LockContext.Result} with the numbers from 1. It is only for {@link
     * #lockStream}.
     */
    public KeyBytes outputKey(KeyBytes resultSecret, UUID jobId, int attempt) {
        return Derivations.outputKey(resultSecret, jobId, attempt);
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
        return envelope(AesGcm.lock(key, content, CheckData.of(context)));
    }

    /** Opens a value of {@link #lock}. The key and all values of the context must be the same. */
    public byte[] open(KeyBytes key, byte[] envelope, LockContext context) throws NotOpened {
        if (envelope.length > MAX_ENVELOPE) {
            throw new NotOpened(NotOpened.Reason.NOT_OPENED);
        }
        byte[] body = body(envelope);
        try {
            return AesGcm.open(key, body, CheckData.of(context));
        } catch (GeneralSecurityException e) {
            throw new NotOpened(NotOpened.Reason.NOT_OPENED);
        }
    }

    /**
     * Encrypts max 4 MiB to a public key. Only the owner of the private key can open it, and nobody
     * can see who sealed it. A public key without 32 bytes, or one that Tink refuses, is an illegal
     * argument.
     */
    public byte[] seal(byte[] publicKey, byte[] content, SealContext context) {
        if (content.length > MAX_SEALED_CONTENT) {
            throw new IllegalArgumentException(
                    "A sealed value has max "
                            + MAX_SEALED_CONTENT
                            + " bytes and not "
                            + content.length);
        }
        return envelope(Hpke.seal(publicKey, content, SealInfo.of(context)));
    }

    /** Opens a value of {@link #seal}. All values of the context must be the same. */
    public byte[] unseal(SealKeyPair pair, byte[] envelope, SealContext context) throws NotOpened {
        if (envelope.length > MAX_SEALED) {
            throw new NotOpened(NotOpened.Reason.NOT_OPENED);
        }
        byte[] body = body(envelope);
        try {
            return Hpke.unseal(pair, body, SealInfo.of(context));
        } catch (GeneralSecurityException e) {
            throw new NotOpened(NotOpened.Reason.NOT_OPENED);
        }
    }

    private static byte[] envelope(byte[] body) {
        return ByteBuffer.allocate(HEAD_SIZE + body.length)
                .put((byte) FORMAT_VERSION)
                .put((byte) SUITE)
                .put(body)
                .array();
    }

    private static byte[] body(byte[] envelope) throws NotOpened {
        if (envelope.length < HEAD_SIZE) {
            throw new NotOpened(NotOpened.Reason.NOT_OPENED);
        }
        if (envelope[0] != FORMAT_VERSION || envelope[1] != SUITE) {
            throw new NotOpened(NotOpened.Reason.UNKNOWN_FORMAT);
        }
        return Arrays.copyOfRange(envelope, HEAD_SIZE, envelope.length);
    }
}
