package docvault.service.document;

import java.io.IOException;
import java.io.InputStream;
import java.time.Duration;
import java.util.function.LongSupplier;

/**
 * A body that must be complete in a fixed time (docs/spec/03, section 7.3). Else a browser that
 * sends one byte now and then could hold its place for ever. The time limit for silence is in
 * application.yml, so one read never waits long.
 */
final class TimedBody extends InputStream {

    static final Duration MOST = Duration.ofMinutes(15);

    private final InputStream body;
    private final LongSupplier nanoTime;
    private final long start;

    TimedBody(InputStream body, LongSupplier nanoTime) {
        this.body = body;
        this.nanoTime = nanoTime;
        this.start = nanoTime.getAsLong();
    }

    @Override
    public int read() throws IOException {
        requireTime();
        return body.read();
    }

    @Override
    public int read(byte[] target, int offset, int count) throws IOException {
        requireTime();
        return body.read(target, offset, count);
    }

    private void requireTime() throws IOException {
        if (nanoTime.getAsLong() - start >= MOST.toNanos()) {
            throw new IOException("the body needs too long");
        }
    }
}
