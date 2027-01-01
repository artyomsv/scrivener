package docvault.stack;

import static java.nio.charset.StandardCharsets.US_ASCII;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.UUID;

/**
 * The keys that part 01, section 4.1, makes of a value of any length. vault-crypto makes them only
 * of 32 bytes, and the one of the browser not at all. The HMAC is written out here (RFC 2104),
 * because javax.crypto belongs only to vault-crypto.
 */
final class Hkdf {

    private static final int BLOCK = 64;

    /** The label and its fields, each with its length before it. */
    private final ByteArrayOutputStream info = new ByteArrayOutputStream();

    private Hkdf(String label) {
        add(label.getBytes(US_ASCII));
    }

    static Hkdf label(String label) {
        return new Hkdf("docvault/v1/" + label);
    }

    Hkdf id(UUID id) {
        return add(
                ByteBuffer.allocate(16)
                        .putLong(id.getMostSignificantBits())
                        .putLong(id.getLeastSignificantBits())
                        .array());
    }

    Hkdf number(int number) {
        return add(ByteBuffer.allocate(Integer.BYTES).putInt(number).array());
    }

    Hkdf text(String text) {
        return add(text.getBytes(US_ASCII));
    }

    private Hkdf add(byte[] field) {
        info.write(field.length >> 8);
        info.write(field.length);
        info.writeBytes(field);
        return this;
    }

    /** With an empty salt, and 32 bytes of output. */
    byte[] of(byte[] input) {
        byte[] last = Arrays.copyOf(info.toByteArray(), info.size() + 1);
        last[info.size()] = 1;
        return hmac(hmac(new byte[0], input), last);
    }

    /**
     * The key is the empty salt or the 32 bytes of the first step, so it is never longer than a
     * block. The input of any length is the text.
     */
    private static byte[] hmac(byte[] key, byte[] text) {
        return sha256(pad(key, 0x5c), sha256(pad(key, 0x36), text));
    }

    private static byte[] pad(byte[] key, int value) {
        byte[] block = Arrays.copyOf(key, BLOCK);
        for (int index = 0; index < BLOCK; index++) {
            block[index] ^= (byte) value;
        }
        return block;
    }

    private static byte[] sha256(byte[] first, byte[] second) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(first);
            return digest.digest(second);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("This Java has no SHA-256", e);
        }
    }
}
