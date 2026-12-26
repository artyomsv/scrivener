package docvault.crypto;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.util.Arrays;

/**
 * Hides the exact size of a content before it is locked (part 02, section 11): 8 bytes with the
 * real length, the content, then zero bytes up to the next step of Padmé.
 */
public final class PaddingFrame {

    static final int HEAD_SIZE = Long.BYTES;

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
                .put(head(content.length))
                .put(content)
                .array();
    }

    /**
     * The start of the frame, for a content that is a stream. The caller writes the content after
     * it, and then zero bytes up to {@link #sizeFor}.
     */
    public static byte[] head(long contentSize) {
        if (contentSize < 0) {
            throw new IllegalArgumentException("A content has no negative size");
        }
        return ByteBuffer.allocate(HEAD_SIZE).putLong(contentSize).array();
    }

    /** Gives the content back. A frame that {@link #wrap} never writes is refused. */
    public static byte[] unwrap(byte[] frame) throws NotOpened {
        if (frame.length < SMALLEST) {
            throw new NotOpened(NotOpened.Reason.NOT_OPENED);
        }
        long size = ByteBuffer.wrap(frame).getLong();
        if (!isFrame(size, frame.length)) {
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

    /**
     * Gives the content of a locked frame while it arrives. The last byte comes out only after the
     * zero bytes and the end of the stream were checked. A frame that no writer makes is a {@link
     * StreamNotOpened}. The end of the result closes the frame.
     *
     * @param frameSize the size that the record of the frame names
     */
    public static InputStream unwrap(OpeningInput frame, long frameSize) throws IOException {
        return new UnwrappingInput(frame, frameSize);
    }

    /** False when no writer puts a content of this size into a frame of that size. */
    static boolean isFrame(long contentSize, long frameSize) {
        return contentSize >= 0
                && contentSize <= frameSize - HEAD_SIZE
                && sizeFor(contentSize) == frameSize;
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
