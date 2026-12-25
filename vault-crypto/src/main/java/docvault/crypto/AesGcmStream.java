package docvault.crypto;

import com.google.crypto.tink.AccessesPartialKey;
import com.google.crypto.tink.InsecureSecretKeyAccess;
import com.google.crypto.tink.StreamingAead;
import com.google.crypto.tink.streamingaead.AesGcmHkdfStreamingKey;
import com.google.crypto.tink.streamingaead.AesGcmHkdfStreamingParameters;
import com.google.crypto.tink.subtle.AesGcmHkdfStreaming;
import com.google.crypto.tink.util.SecretBytes;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.GeneralSecurityException;
import java.util.Arrays;

/**
 * The stream of suite 1: a header, then parts of 1 MiB with one tag each. Tink makes the salt and
 * the nonce prefix of each stream itself, and nobody can give one.
 */
final class AesGcmStream {

    private static final int PART_SIZE = 1024 * 1024;

    /** Header length (1), salt (32) and nonce prefix (7). They count for the first part. */
    private static final int HEADER_SIZE = 40;

    private static final AesGcmHkdfStreamingParameters PARAMETERS = parameters();

    private AesGcmStream() {}

    /** Closing the result writes a valid last part, also after a fault of the source. */
    static OutputStream lock(KeyBytes key, OutputStream target, byte[] checkData)
            throws IOException {
        try {
            return streaming(key).newEncryptingStream(target, checkData);
        } catch (GeneralSecurityException e) {
            throw notHere(e);
        }
    }

    static InputStream open(KeyBytes key, InputStream source, byte[] checkData) throws IOException {
        try {
            return streaming(key).newDecryptingStream(source, checkData);
        } catch (GeneralSecurityException e) {
            throw notHere(e);
        }
    }

    /** The size of the stream for content of this size. Empty content has one part too. */
    static long size(long contentSize) {
        if (contentSize < 0) {
            throw new IllegalArgumentException("A size is never negative");
        }
        long withHeader = HEADER_SIZE + contentSize;
        long parts = Math.ceilDiv(withHeader, PART_SIZE - AesGcm.TAG_SIZE);
        return withHeader + parts * AesGcm.TAG_SIZE;
    }

    @AccessesPartialKey
    private static StreamingAead streaming(KeyBytes key) throws GeneralSecurityException {
        byte[] copy = key.copy();
        try {
            SecretBytes secret = SecretBytes.copyFrom(copy, InsecureSecretKeyAccess.get());
            return AesGcmHkdfStreaming.create(AesGcmHkdfStreamingKey.create(PARAMETERS, secret));
        } finally {
            Arrays.fill(copy, (byte) 0);
        }
    }

    private static AesGcmHkdfStreamingParameters parameters() {
        try {
            return AesGcmHkdfStreamingParameters.builder()
                    .setKeySizeBytes(KeyBytes.SIZE)
                    .setDerivedAesGcmKeySizeBytes(KeyBytes.SIZE)
                    .setHkdfHashType(AesGcmHkdfStreamingParameters.HashType.SHA256)
                    .setCiphertextSegmentSizeBytes(PART_SIZE)
                    .build();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Tink refuses the values of suite 1", e);
        }
    }

    private static IllegalStateException notHere(GeneralSecurityException cause) {
        return new IllegalStateException("AES-GCM-HKDF streaming does not work here", cause);
    }
}
