package docvault.gateway;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.zip.CRC32;

/** Large bodies that no test holds as a whole. */
final class TestBytes {

    /** Number of bytes and their check sum. */
    record Seen(long count, long sum) {}

    private static final byte[] PIECE = new byte[64 * 1024];

    static {
        for (int i = 0; i < PIECE.length; i++) {
            PIECE[i] = (byte) (i ^ (i >> 8));
        }
    }

    private TestBytes() {}

    /** The same bytes for the same count. */
    static Seen write(OutputStream out, long count) throws IOException {
        CRC32 sum = new CRC32();
        for (long left = count; left > 0; left -= PIECE.length) {
            int length = (int) Math.min(left, PIECE.length);
            out.write(PIECE, 0, length);
            sum.update(PIECE, 0, length);
        }
        out.flush();
        return new Seen(count, sum.getValue());
    }

    static Seen read(InputStream in) throws IOException {
        CRC32 sum = new CRC32();
        long count = 0;
        byte[] piece = new byte[PIECE.length];
        for (int length = in.read(piece); length != -1; length = in.read(piece)) {
            sum.update(piece, 0, length);
            count += length;
        }
        return new Seen(count, sum.getValue());
    }
}
