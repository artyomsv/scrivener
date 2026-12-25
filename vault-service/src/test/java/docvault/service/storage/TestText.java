package docvault.service.storage;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * A stream of any length that needs no memory. Each block of 16 bytes has its number, so a lost or
 * moved part is seen.
 */
public final class TestText extends InputStream {

    private static final int BLOCK = 16;

    private final long length;
    private long place;
    private byte[] block = new byte[0];

    public TestText(long length) {
        this.length = length;
    }

    @Override
    public int read() {
        if (place == length) {
            return -1;
        }
        int inBlock = (int) (place % BLOCK);
        if (inBlock == 0) {
            block = "TEST-%011d".formatted(place / BLOCK).getBytes(StandardCharsets.US_ASCII);
        }
        place++;
        return block[inBlock];
    }

    @Override
    public int read(byte[] target, int offset, int count) {
        int got = 0;
        while (got < count && place < length) {
            target[offset + got] = (byte) read();
            got++;
        }
        return got == 0 && count > 0 ? -1 : got;
    }
}
