package docvault.service.db;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;

/** For a test that needs two transactions at the same time, in a known order. */
public final class RowLocks {

    private static final String WAITING = "SELECT count(*) FROM pg_locks WHERE NOT granted";

    /** Shorter than the lock limit of the role. */
    private static final Duration LIMIT = Duration.ofSeconds(4);

    private RowLocks() {}

    /** How many transactions wait for another one now. */
    public static int waiting() throws IOException, InterruptedException {
        return Integer.parseInt(TestDatabase.shared().asSuperuser(WAITING));
    }

    public static void untilOneWaits() {
        untilSoManyWait(1);
    }

    /** Each question runs a program in the container of the database, so this is no busy loop. */
    public static void untilSoManyWait(int transactions) {
        Instant end = Instant.now().plus(LIMIT);
        try {
            while (waiting() < transactions) {
                assertTrue(Instant.now().isBefore(end), "too few wait for the other transaction");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
