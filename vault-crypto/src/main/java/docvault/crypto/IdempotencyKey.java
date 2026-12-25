package docvault.crypto;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.UUID;

/**
 * The random key of a request that creates a record (part 02, section 6.8). It opens nothing. The
 * database gets only the two values below, and they show neither the key nor the body.
 */
public final class IdempotencyKey {

    private final byte[] bytes;

    private IdempotencyKey(byte[] bytes) {
        this.bytes = bytes;
    }

    public static IdempotencyKey of(UUID value) {
        return new IdempotencyKey(
                ByteBuffer.allocate(2 * Long.BYTES)
                        .putLong(value.getMostSignificantBits())
                        .putLong(value.getLeastSignificantBits())
                        .array());
    }

    /** SHA-256 of the 16 bytes. */
    public byte[] hash() {
        try {
            return MessageDigest.getInstance("SHA-256").digest(bytes);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("This Java has no SHA-256", e);
        }
    }

    /**
     * The check value of one request. A body can be short and easy to guess, so it is an HMAC with
     * this key and no plain hash. No path holds the byte 0, so it separates the two parts.
     */
    public byte[] bodyCheck(String path, byte[] body) {
        if (path.indexOf('\0') >= 0) {
            throw new IllegalArgumentException("A path has no byte 0");
        }
        byte[] start = path.getBytes(StandardCharsets.UTF_8);
        return HmacSha256.of(
                bytes,
                ByteBuffer.allocate(start.length + 1 + body.length)
                        .put(start)
                        .put((byte) 0)
                        .put(body)
                        .array());
    }

    @Override
    public String toString() {
        return "IdempotencyKey";
    }
}
