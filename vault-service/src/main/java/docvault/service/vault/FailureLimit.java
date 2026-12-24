package docvault.service.vault;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

/** Stops the noise of many wrong keys. It is no wall against guessing (docs/spec/01, 8.4). */
final class FailureLimit {

    // L08
    static final int MAX_FAILED = 10;
    static final Duration WINDOW = Duration.ofMinutes(10);
    static final Duration RETRY_AFTER = Duration.ofMinutes(10);

    private FailureLimit() {}

    /**
     * Counts only what is still in the window.
     *
     * @param failedAt when the failed checks of this user failed, in any order
     */
    static boolean isReached(List<Instant> failedAt, Instant now) {
        Instant start = now.minus(WINDOW);
        return failedAt.stream().filter(time -> time.isAfter(start)).count() >= MAX_FAILED;
    }
}
