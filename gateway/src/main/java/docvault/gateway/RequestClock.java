package docvault.gateway;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.time.Duration;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * Ends a request that does not arrive in time. It runs from the first byte, so it also covers the
 * TLS handshake and the headers, which come before our handler. The JDK server has only one time
 * for all routes, and files need a longer one.
 *
 * <p>The end is an interrupt: Java then closes the connection on which the thread waits.
 */
final class RequestClock {

    private static final ScopedValue<RequestClock> CURRENT = ScopedValue.newInstance();

    private final Thread thread;
    private boolean stopped;

    private RequestClock(Thread thread) {
        this.thread = thread;
    }

    /** Runs all work for one request in this thread. */
    static void run(Duration limit, ScheduledExecutorService timer, Runnable request) {
        RequestClock clock = new RequestClock(Thread.currentThread());
        ScheduledFuture<?> end =
                timer.schedule(clock::expire, limit.toNanos(), TimeUnit.NANOSECONDS);
        try {
            ScopedValue.where(CURRENT, clock).run(request);
        } finally {
            clock.stop();
            end.cancel(false);
        }
    }

    /** The clock of the request that this thread works on. */
    static RequestClock current() {
        return CURRENT.get();
    }

    synchronized void stop() {
        stopped = true;
    }

    /** The same body. Its end stops the clock. */
    InputStream watch(InputStream body) {
        return new FilterInputStream(body) {
            @Override
            public int read() throws IOException {
                return stopAtEnd(super.read());
            }

            @Override
            public int read(byte[] target, int offset, int length) throws IOException {
                return stopAtEnd(super.read(target, offset, length));
            }
        };
    }

    private int stopAtEnd(int result) {
        if (result == -1) {
            stop();
        }
        return result;
    }

    @SuppressWarnings("Interruption") // The interrupt is the purpose of this class.
    private synchronized void expire() {
        if (!stopped) {
            thread.interrupt();
        }
    }
}
