package docvault.service.storage;

import java.io.IOException;
import java.io.InputStream;
import java.util.Objects;

/**
 * Gives exactly the announced number of bytes, or fails. It looks for the end of the source before
 * it gives the last bytes. So S3 never gets a complete request for a source that is too long, which
 * the client library would cut without a word.
 */
final class KnownLengthStream extends InputStream {

    private final InputStream source;
    private long left;

    KnownLengthStream(InputStream source, long length) {
        this.source = source;
        this.left = length;
    }

    @Override
    public int read() throws IOException {
        byte[] one = new byte[1];
        return read(one, 0, 1) == -1 ? -1 : Byte.toUnsignedInt(one[0]);
    }

    @Override
    public int read(byte[] target, int offset, int count) throws IOException {
        Objects.checkFromIndexSize(offset, count, target.length);
        if (count == 0) {
            return 0;
        }
        if (left == 0) {
            return -1;
        }
        int got = fromSource(target, offset, (int) Math.min(count, left));
        left -= got;
        return got;
    }

    private int fromSource(byte[] target, int offset, int count) throws BrokenSourceException {
        try {
            int got = source.read(target, offset, count);
            boolean isTooShort = got < 1;
            if (isTooShort || (got == left && source.read() != -1)) {
                throw new BrokenSourceException();
            }
            return got;
        } catch (IOException e) {
            // The caller knows its own stream. Its text may not come into our fault.
            throw new BrokenSourceException();
        }
    }
}
