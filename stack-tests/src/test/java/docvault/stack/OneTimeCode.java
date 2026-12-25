package docvault.stack;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.Arrays;
import java.util.Locale;

/**
 * Makes the codes of a second factor, as the app on the phone of a person does (RFC 6238): HMAC
 * with SHA-1, 6 digits, a new code each 30 seconds. The HMAC is written out here (RFC 2104),
 * because javax.crypto belongs only to vault-crypto.
 */
final class OneTimeCode {

    private static final int BLOCK = 64;

    private static final int SECONDS = 30;

    private OneTimeCode() {}

    /** The code of this moment, or with 1 the next one. */
    static String of(String key, int later) throws NoSuchAlgorithmException {
        long step = Instant.now().getEpochSecond() / SECONDS + later;
        return at(key.getBytes(UTF_8), step);
    }

    static String at(byte[] key, long step) throws NoSuchAlgorithmException {
        byte[] time = ByteBuffer.allocate(Long.BYTES).putLong(step).array();
        byte[] hash = sha1(pad(key, 0x5c), sha1(pad(key, 0x36), time));
        int place = hash[hash.length - 1] & 0xf;
        int number = ByteBuffer.wrap(hash).getInt(place) & Integer.MAX_VALUE;
        return String.format(Locale.ROOT, "%06d", number % 1_000_000);
    }

    private static byte[] pad(byte[] key, int value) {
        byte[] block = Arrays.copyOf(key, BLOCK);
        for (int index = 0; index < BLOCK; index++) {
            block[index] ^= (byte) value;
        }
        return block;
    }

    private static byte[] sha1(byte[] first, byte[] second) throws NoSuchAlgorithmException {
        // nosemgrep: java.lang.security.audit.crypto.use-of-sha1.use-of-sha1 for TOTP apps
        MessageDigest digest = MessageDigest.getInstance("SHA-1");
        digest.update(first);
        return digest.digest(second);
    }
}
