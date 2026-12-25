package docvault.crypto;

import java.nio.ByteBuffer;
import java.util.Arrays;

/**
 * Hides the exact size of a content before it is locked (part 02, section 11): 8 bytes with the
 * real length, the content, then zero bytes up to the next step of Padmé.
 */
public final class PaddingFrame {

    private static final int HEAD_SIZE = Long.BYTES;

    private static final int SMALLEST = 256;

    private PaddingFrame() {}

    /** The size of the frame around a content of this size. A stream needs it before its start. */
    public static long sizeFor(long contentSize) {
        if (contentSize < 0) {
            throw new IllegalArgumentException("A content has no negative size");
        }
        return paddedLength(Math.addExact(HEAD_SIZE, contentSize));
    }

    public static byte[] wrap(byte[] content) {
        return ByteBuffer.allocate(Math.toIntExact(sizeFor(content.length)))
                .putLong(content.length)
                .put(content)
                .array();
    }

    /** Gives the content back. A frame that {@link #wrap} never writes is refused. */
    public static byte[] unwrap(byte[] frame) throws NotOpened {
        if (frame.length < SMALLEST) {
            throw new NotOpened(NotOpened.Reason.NOT_OPENED);
        }
        long size = ByteBuffer.wrap(frame).getLong();
        if (size < 0 || size > frame.length - HEAD_SIZE || sizeFor(size) != frame.length) {
            throw new NotOpened(NotOpened.Reason.NOT_OPENED);
        }
        int end = HEAD_SIZE + (int) size;
        for (int at = end; at < frame.length; at++) {
            if (frame[at] != 0) {
                throw new NotOpened(NotOpened.Reason.NOT_OPENED);
            }
        }
        return Arrays.copyOfRange(frame, HEAD_SIZE, end);
    }

    /** The length includes the 8 bytes at the start. */
    static long paddedLength(long length) {
        if (length <= SMALLEST) {
            return SMALLEST;
        }
        int exponent = Long.SIZE - 1 - Long.numberOfLeadingZeros(length);
        int bits = Integer.SIZE - Integer.numberOfLeadingZeros(exponent);
        long mask = (1L << (exponent - bits)) - 1;
        return (length + mask) & ~mask;
    }
}
