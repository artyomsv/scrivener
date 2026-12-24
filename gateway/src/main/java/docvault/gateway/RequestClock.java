package docvault.gateway;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * Ends a request that does not arrive in time, and a call that takes too long. It runs from the
 * first byte, so it also covers the TLS handshake and the headers, which come before our handler.
 * The JDK server has only one time for all routes, and files need a longer one.
 *
 * <p>The end is an interrupt: Java then closes the connection on which the thread waits. If it
 * waits for the client of the job route, the client gives up, and the server closes the connection.
 */
final class RequestClock {

    private static final ScopedValue<RequestClock> CURRENT = ScopedValue.newInstance();

    private final Thread thread;
    private boolean stopped;
    private boolean ended;

    private RequestClock(Thread thread) {
        this.thread = thread;
    }

    /** Runs all work for one request in this thread. */
    static void run(Limits limits, ScheduledExecutorService timer, Runnable request) {
        RequestClock clock = new RequestClock(Thread.currentThread());
        ScheduledFuture<?> arrival =
                timer.schedule(clock::expire, limits.requestTime().toNanos(), TimeUnit.NANOSECONDS);
        ScheduledFuture<?> end =
                timer.schedule(
                        clock::expireCall, limits.callTime().toNanos(), TimeUnit.NANOSECONDS);
        try {
            ScopedValue.where(CURRENT, clock).run(request);
        } finally {
            clock.end();
            arrival.cancel(false);
            end.cancel(false);
        }
    }

    /** The clock of the request that this thread works on. */
    static RequestClock current() {
        return CURRENT.get();
    }

    /** The request is there, or it has the longer time of a file. The time of the call goes on. */
    synchronized void stop() {
        stopped = true;
    }

    private synchronized void end() {
        stopped = true;
        ended = true;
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

    /** Without this, a service that never answers holds one of the few places forever. */
    @SuppressWarnings("Interruption") // The interrupt is the purpose of this class.
    private synchronized void expireCall() {
        if (!ended) {
            thread.interrupt();
        }
    }
}
