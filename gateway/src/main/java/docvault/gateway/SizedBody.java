package docvault.gateway;

import java.io.IOException;
import java.io.InputStream;

/**
 * A request body up to a limit, without holding it. Over the limit it ends early, so ask {@link
 * #isTooLarge} before you believe what was read.
 */
final class SizedBody extends InputStream {

    private final InputStream body;
    private final int limit;
    private long size;

    SizedBody(InputStream body, int limit) {
        this.body = body;
        this.limit = limit;
    }

    @Override
    public int read() throws IOException {
        byte[] one = new byte[1];
        return read(one, 0, 1) == -1 ? -1 : Byte.toUnsignedInt(one[0]);
    }

    @Override
    public int read(byte[] target, int offset, int length) throws IOException {
        if (isTooLarge()) {
            return -1;
        }
        int count = body.read(target, offset, length);
        if (count > 0) {
            size += count;
        }
        return isTooLarge() ? -1 : count;
    }

    /** The rest counts too. It also fails here if the connection broke before the end. */
    void readRest() throws IOException {
        byte[] piece = new byte[8 * 1024];
        while (read(piece) != -1) {
            // Only the number of bytes matters.
        }
    }

    boolean isTooLarge() {
        return size > limit;
    }
}
