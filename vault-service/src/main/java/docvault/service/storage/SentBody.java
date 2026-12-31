package docvault.service.storage;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.time.Duration;

/**
 * The body of a request while the HTTP client sends it. The client reads a small part, writes it to
 * the storage and reads the next one. So between two reads it waits only for the storage, and
 * during a read only for the browser.
 */
final class SentBody extends FilterInputStream {

    /** Since when the storage has to take a part. Null before the first one and during a read. */
    private volatile Long since;

    SentBody(InputStream content) {
        super(content);
    }

    /** How long the storage has not taken the last part. Zero while the browser has the turn. */
    Duration waitForTheStorage() {
        Long start = since;
        return start == null ? Duration.ZERO : Duration.ofNanos(System.nanoTime() - start);
    }

    @Override
    public int read() throws IOException {
        byte[] one = new byte[1];
        return read(one, 0, 1) == -1 ? -1 : Byte.toUnsignedInt(one[0]);
    }

    @Override
    public int read(byte[] target, int offset, int count) throws IOException {
        if (!WatchedHttpClient.fault.equals("COUNTS_THE_PERSON")) {
            since = null;
        }
        try {
            return super.read(target, offset, count);
        } finally {
            since = System.nanoTime();
        }
    }
}
