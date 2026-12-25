package docvault.crypto;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Arrays;

/** Content, sizes and short ways for the tests of the stream. */
final class Streams {

    /** A part of the locked stream. The first one holds the header too. */
    static final int PART = 1_048_576;

    /** Readable bytes of a full first part and of each other full part (part 01, section 5). */
    static final int FIRST = 1_048_520;

    static final int NEXT = 1_048_560;

    /** The context of V11. */
    static final LockContext.Content CONTEXT =
            new LockContext.Content(
                    Vectors.VAULT, "stored_object", Vectors.RECORD, ContentPart.CONTENT, 1);

    private static final Suite1 SUITE = new Suite1();

    private Streams() {}

    /** Two parts are never the same, and no byte is zero. */
    static byte[] content(int size) {
        byte[] content = new byte[size];
        for (int at = 0; at < size; at++) {
            content[at] = (byte) ((at ^ (at >>> 11)) | 1);
        }
        return content;
    }

    static byte[] lock(KeyBytes key, byte[] content) throws IOException {
        ByteArrayOutputStream target = new ByteArrayOutputStream();
        try (LockingOutput stream = SUITE.lockStream(key, target, CONTEXT)) {
            stream.write(content);
            stream.finish();
        }
        return target.toByteArray();
    }

    static OpeningInput open(KeyBytes key, byte[] envelope) throws NotOpened, IOException {
        return SUITE.openStream(key, new ByteArrayInputStream(envelope), CONTEXT);
    }

    /** The bytes of one part in the envelope. The first one starts with the envelope bytes. */
    static byte[] part(byte[] envelope, int number) {
        int start = number == 0 ? 0 : 2 + number * PART;
        return Arrays.copyOfRange(
                envelope, start, Math.min(2 + (number + 1) * PART, envelope.length));
    }

    static byte[] join(byte[]... pieces) {
        ByteArrayOutputStream joined = new ByteArrayOutputStream();
        for (byte[] piece : pieces) {
            joined.writeBytes(piece);
        }
        return joined.toByteArray();
    }
}
