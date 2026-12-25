package docvault.crypto;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import javax.crypto.Cipher;
import javax.crypto.KDF;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.HKDFParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;

/**
 * Builds streams without Tink, by the <a
 * href="https://developers.google.com/tink/streaming-aead/aes_gcm_hkdf_streaming">wire format of
 * Tink</a>. So a stream can have a form that no writer of the product makes.
 */
class StreamFormTest {

    private static final byte[] KEY = Samples.counting(0x60, 32);

    private static final byte[] SALT = Samples.counting(0x10, 32);

    private static final byte[] NONCE_PREFIX = Samples.counting(0x50, 7);

    @Test
    void aStreamWithoutTinkOpens() throws GeneralSecurityException, NotOpened, IOException {
        byte[] first = Streams.content(Streams.FIRST);
        byte[] last = Streams.content(100);

        try (KeyBytes key = KeyBytes.copyOf(KEY);
                OpeningInput stream = Streams.open(key, build(first, last))) {
            assertArrayEquals(Streams.join(first, last), stream.readAllBytes());
            assertTrue(stream.isComplete());
        }
    }

    /**
     * An empty last part behind a full one. Each part is good, and Tink takes it. But the content
     * has a shorter stream, and one content has only one size.
     */
    @Test
    void aStreamThatIsLongerThanItsContentNeedsIsNotOpened()
            throws GeneralSecurityException, NotOpened, IOException {
        byte[] first = Streams.content(Streams.FIRST);

        try (KeyBytes key = KeyBytes.copyOf(KEY);
                OpeningInput stream = Streams.open(key, build(first, new byte[0]))) {
            assertArrayEquals(first, stream.readNBytes(first.length));
            assertThrows(StreamNotOpened.class, stream::read);
            assertFalse(stream.isComplete());
        }
    }

    private static byte[] build(byte[]... parts) throws GeneralSecurityException {
        SecretKeySpec key = new SecretKeySpec(streamKey(), "AES");
        byte[] stream = Streams.join(new byte[] {1, 1, 40}, SALT, NONCE_PREFIX);
        for (int number = 0; number < parts.length; number++) {
            byte[] nonce =
                    ByteBuffer.allocate(12)
                            .put(NONCE_PREFIX)
                            .putInt(number)
                            .put((byte) (number == parts.length - 1 ? 1 : 0))
                            .array();
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(128, nonce));
            stream = Streams.join(stream, cipher.doFinal(parts[number]));
        }
        return stream;
    }

    /** The check data is the HKDF info. */
    private static byte[] streamKey() throws GeneralSecurityException {
        byte[] checkData = CheckData.of(Streams.CONTEXT);
        assertArrayEquals(Vectors.encoding("V11"), checkData);
        return KDF.getInstance("HKDF-SHA256")
                .deriveData(
                        HKDFParameterSpec.ofExtract()
                                .addIKM(KEY)
                                .addSalt(SALT)
                                .thenExpand(checkData, 32));
    }
}
