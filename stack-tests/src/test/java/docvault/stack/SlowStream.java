package docvault.stack;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * A file on a slow line. It gives its first part at once, and then 1 MiB each second. Meanwhile a
 * search can look at the programs on the way. The last MiB waits until the search has ended, so a
 * slow search never meets a file that is through. After {@link #goOn} the rest comes at full speed.
 *
 * <p>How long the last MiB can wait depends on the way. The service gives up an upload without a
 * new byte after 30 s, and then the test is red. It has no such limit for a download that nobody
 * reads: it waits for its client.
 */
final class SlowStream extends FilterInputStream {

    private static final int STEP = 16 * 1024;

    private static final long PER_SECOND = 1 << 20;

    private static final long LAST = 1 << 20;

    private final long size;

    private final long atOnce;

    private final AtomicLong given = new AtomicLong();

    private final CountDownLatch middle = new CountDownLatch(1);

    private final CountDownLatch rest = new CountDownLatch(1);

    private volatile boolean isBroken;

    /** Only the thread that reads uses it. */
    private long slowSince;

    SlowStream(InputStream content, long size, long atOnce) {
        super(content);
        this.size = size;
        this.atOnce = atOnce;
    }

    /** The bytes that the reader has. */
    long given() {
        return given.get();
    }

    /** Waits until the first part is through and the reader wants more. */
    void awaitMiddle() throws InterruptedException {
        boolean isThere = middle.await(Stack.LIMIT.toSeconds(), TimeUnit.SECONDS);
        assertTrue(isThere, () -> "only " + given + " bytes are on the way");
    }

    void goOn() {
        rest.countDown();
    }

    /** The line breaks: the reader gets a fault and not the rest. */
    void breakOff() {
        isBroken = true;
        rest.countDown();
    }

    @Override
    public int read() throws IOException {
        byte[] one = new byte[1];
        return read(one, 0, 1) < 0 ? -1 : one[0] & 0xff;
    }

    @Override
    public int read(byte[] target, int offset, int count) throws IOException {
        if (given.get() >= atOnce && rest.getCount() > 0) {
            if (middle.getCount() > 0) {
                slowSince = System.nanoTime();
                middle.countDown();
            }
            waitForATurn();
        }
        if (isBroken) {
            throw new IOException("TEST-end in the middle");
        }
        int got = super.read(target, offset, Math.min(count, STEP));
        given.addAndGet(Math.max(got, 0));
        return got;
    }

    private void waitForATurn() throws InterruptedIOException {
        long slow = given.get() - atOnce;
        long due = slow * Duration.ofSeconds(1).toNanos() / PER_SECOND;
        long wait = slowSince + due - System.nanoTime();
        if (size - given.get() <= LAST) {
            wait = Duration.ofMinutes(5).toNanos();
        }
        try {
            // Early only when the rest may go.
            boolean isFree = rest.await(wait, TimeUnit.NANOSECONDS);
            if (!isFree && size - given.get() <= LAST) {
                throw new InterruptedIOException("nobody lets the rest go");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new InterruptedIOException();
        }
    }
}
