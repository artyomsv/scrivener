package docvault.service.web;

import java.time.Duration;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.function.LongSupplier;

/**
 * L24: one bucket of requests per user (docs/spec/03, section 7.3). A full bucket holds the peak. A
 * request takes one, and the bucket fills again with the rate.
 *
 * <p>Of each bucket we keep only the time at which it is full again. After this time the entry says
 * nothing, so it is deleted. The "sub" is in no log line, no metric and no text of this class.
 */
final class UserRates {

    /** The peak is 60 with the usual rate of 20. */
    static final int PEAK_SECONDS = 3;

    static final int MOST_RATE = 1_000;

    /** The memory has a limit, also when very many people come at the same time. */
    static final int MOST_USERS = 1_000;

    private static final long PEAK = Duration.ofSeconds(PEAK_SECONDS).toNanos();

    private final long perRequest;
    private final LongSupplier nanoTime;
    private final Map<String, Long> fullAt = new HashMap<>();

    private long cleanedAt;

    UserRates(int perSecond, LongSupplier nanoTime) {
        if (perSecond < 1 || perSecond > MOST_RATE) {
            throw new IllegalArgumentException("docvault.web.max-rate is not 1 to " + MOST_RATE);
        }
        this.perRequest = Duration.ofSeconds(1).toNanos() / perSecond;
        this.nanoTime = nanoTime;
        this.cleanedAt = nanoTime.getAsLong();
    }

    /** False when the bucket of this user is empty. A refused request takes nothing. */
    synchronized boolean take(String sub) {
        long now = nanoTime.getAsLong();
        if (now - cleanedAt >= PEAK) {
            deleteFull(now);
        }
        Long known = fullAt.get(sub);
        long missing = known == null ? 0 : Math.max(0, known - now);
        if (missing + perRequest > PEAK) {
            return false;
        }
        if (known == null) {
            makeRoom(now);
        }
        fullAt.put(sub, now + missing + perRequest);
        return true;
    }

    synchronized int users() {
        return fullAt.size();
    }

    private void deleteFull(long now) {
        fullAt.values().removeIf(time -> time - now <= 0);
        cleanedAt = now;
    }

    /**
     * The fullest bucket goes. Its user gets back only what is missing there, and a user who sends
     * too much stays refused.
     */
    private void makeRoom(long now) {
        if (fullAt.size() < MOST_USERS) {
            return;
        }
        deleteFull(now);
        if (fullAt.size() == MOST_USERS) {
            Comparator<Map.Entry<String, Long>> byMissing =
                    Comparator.comparingLong(entry -> entry.getValue() - now);
            fullAt.remove(Collections.min(fullAt.entrySet(), byMissing).getKey());
        }
    }
}
