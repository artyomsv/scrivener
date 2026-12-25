package docvault.crypto;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;

/**
 * The function {@code enc} of part 01, section 4. It builds each HKDF {@code info}, each HPKE
 * {@code info}, all check data and the text of the check value. Each part stands behind its length,
 * so two different lists of fields never give the same bytes.
 */
final class Encoding {

    private static final int MAX_FIELD = 65_535;

    private static final int MAX_BYTE = 255;

    private final ByteArrayOutputStream target = new ByteArrayOutputStream();

    private Encoding() {}

    static Encoding of(Label label) {
        return new Encoding().text(label.text());
    }

    Encoding id(UUID value) {
        return add(
                ByteBuffer.allocate(2 * Long.BYTES)
                        .putLong(value.getMostSignificantBits())
                        .putLong(value.getLeastSignificantBits())
                        .array());
    }

    /**
     * UTF-8 without a normalisation. A half of a surrogate pair is refused: {@code getBytes} writes
     * a question mark for it, and then two different texts give the same bytes.
     */
    Encoding text(String value) {
        ByteBuffer encoded;
        try {
            encoded = StandardCharsets.UTF_8.newEncoder().encode(CharBuffer.wrap(value));
        } catch (CharacterCodingException e) {
            throw new IllegalArgumentException("A text field is no valid Unicode", e);
        }
        byte[] bytes = new byte[encoded.remaining()];
        encoded.get(bytes);
        return add(bytes);
    }

    /** One byte, only for the format version and the suite. */
    Encoding u8(int value) {
        if (value < 0 || value > MAX_BYTE) {
            throw new IllegalArgumentException("A U8 field is not from 0 to " + MAX_BYTE);
        }
        return add(new byte[] {(byte) value});
    }

    Encoding integer(int value) {
        if (value < 0) {
            throw new IllegalArgumentException("An INT field is never negative");
        }
        return add(ByteBuffer.allocate(Integer.BYTES).putInt(value).array());
    }

    /** Milliseconds. A smaller part of the time is not bound. */
    Encoding time(Instant value) {
        return add(ByteBuffer.allocate(Long.BYTES).putLong(value.toEpochMilli()).array());
    }

    Encoding bytes(byte[] value) {
        return add(value);
    }

    byte[] toBytes() {
        return target.toByteArray();
    }

    private Encoding add(byte[] field) {
        if (field.length > MAX_FIELD) {
            throw new IllegalArgumentException(
                    "A field has max " + MAX_FIELD + " bytes and not " + field.length);
        }
        target.write(field.length >>> Byte.SIZE);
        target.write(field.length);
        target.writeBytes(field);
        return this;
    }
}
