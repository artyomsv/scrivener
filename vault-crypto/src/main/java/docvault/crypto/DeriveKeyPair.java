package docvault.crypto;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * {@code DeriveKeyPair} of <a href="https://www.rfc-editor.org/rfc/rfc9180.html#section-7.1.3">RFC
 * 9180, section 7.1.3</a>, for X25519 with HKDF-SHA256. Tink has no such function.
 *
 * <p>The RFC extracts and expands in two steps with an empty salt. This is one call of {@link Hkdf}
 * with the labeled input and the labeled info of the RFC.
 */
final class DeriveKeyPair {

    /** The version text of the RFC and the ID of the KEM {@code 0x0020}. */
    private static final byte[] START = ascii("HPKE-v1KEM\0\040");

    private static final byte[] INPUT_LABEL = ascii("dkp_prk");

    private static final byte[] OUTPUT_LABEL = ascii("sk");

    private DeriveKeyPair() {}

    /** The caller closes the pair, and the input too. The input is used for nothing else. */
    static SealKeyPair of(KeyBytes input) {
        byte[] privateKey = privateKey(input);
        try {
            KeyBytes key = KeyBytes.copyOf(privateKey);
            return new SealKeyPair(key, Hpke.publicKey(key));
        } finally {
            Arrays.fill(privateKey, (byte) 0);
        }
    }

    private static byte[] privateKey(KeyBytes input) {
        byte[] info =
                ByteBuffer.allocate(Short.BYTES + START.length + OUTPUT_LABEL.length)
                        .putShort((short) KeyBytes.SIZE)
                        .put(START)
                        .put(OUTPUT_LABEL)
                        .array();
        byte[] labeled = new byte[START.length + INPUT_LABEL.length + KeyBytes.SIZE];
        byte[] copy = input.copy();
        try {
            ByteBuffer.wrap(labeled).put(START).put(INPUT_LABEL).put(copy);
            return Hkdf.derive(labeled, info);
        } finally {
            Arrays.fill(copy, (byte) 0);
            Arrays.fill(labeled, (byte) 0);
        }
    }

    private static byte[] ascii(String text) {
        return text.getBytes(StandardCharsets.US_ASCII);
    }
}
