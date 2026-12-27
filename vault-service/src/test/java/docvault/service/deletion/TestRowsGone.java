package docvault.service.deletion;

import jakarta.enterprise.event.Observes;
import jakarta.inject.Singleton;
import java.util.concurrent.atomic.AtomicInteger;

/** Counts how often the deletion round was woken up. No round runs by itself in a test. */
@Singleton
public class TestRowsGone {

    public final AtomicInteger wakeUps = new AtomicInteger();

    /** What a round would do at once. */
    public volatile Runnable round = () -> {};

    void count(@Observes RowsGone event) {
        wakeUps.incrementAndGet();
        round.run();
    }
}
