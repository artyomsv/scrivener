package docvault.service.web;

import io.quarkus.test.Mock;
import jakarta.inject.Singleton;
import java.time.Duration;

/** The real clock, until a test stops it. It never goes back, as the real one. */
@Mock
@Singleton
public class TestClock extends SteadyClock {

    private long ahead;
    private Long stopped;

    @Override
    public synchronized long nanoTime() {
        return stopped == null ? System.nanoTime() + ahead : stopped;
    }

    /** Only for a running clock. */
    public synchronized void skip(Duration time) {
        ahead += time.toNanos();
    }

    public synchronized void stop() {
        stopped = nanoTime();
    }

    /** Only for a stopped clock. */
    public synchronized void move(Duration time) {
        stopped += time.toNanos();
    }

    public synchronized void start() {
        ahead = stopped - System.nanoTime();
        stopped = null;
    }
}
