package docvault.stack;

import static java.nio.charset.StandardCharsets.US_ASCII;

import java.io.InputStream;
import java.util.Arrays;

/**
 * A made file with a marker in each 4 KB, so also a small part of it shows the marker. It makes its
 * bytes while somebody reads them, and nobody holds the whole file. Each block has its number, so
 * two files are equal only when all blocks are in their place.
 */
final class MadeFile extends InputStream {

    /** The service knows a PDF by this start. */
    static final String PDF = "%PDF-";

    /** The start of no type that the service takes. */
    static final String OTHER = "TEST-";

    private static final int BLOCK = 4096;

    private final byte[] block = new byte[BLOCK];

    private final long size;

    private long position;

    MadeFile(String start, Marker marker, long size) {
        this.size = size;
        Arrays.fill(block, (byte) '.');
        put(0, start + "\n" + marker.text() + "\n");
    }

    private void put(int at, String text) {
        byte[] bytes = text.getBytes(US_ASCII);
        System.arraycopy(bytes, 0, block, at, bytes.length);
    }

    @Override
    public int read() {
        byte[] one = new byte[1];
        return read(one, 0, 1) < 0 ? -1 : one[0];
    }

    @Override
    public int read(byte[] target, int offset, int count) {
        if (count == 0) {
            return 0;
        }
        if (position == size) {
            return -1;
        }
        int at = Math.toIntExact(position % BLOCK);
        if (at == 0) {
            put(BLOCK - 9, "%08d\n".formatted(position / BLOCK));
        }
        int part = Math.toIntExact(Math.min(Math.min(count, BLOCK - at), size - position));
        System.arraycopy(block, at, target, offset, part);
        position += part;
        return part;
    }
}
