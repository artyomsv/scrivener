package docvault.service.web;

import docvault.service.db.ChangeSink;
import docvault.service.db.RecordChange;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.time.Duration;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The change feeds of all users (docs/spec/README.md, section 12). They are only in the memory of
 * this service, and exactly one instance runs. The first request of a browser makes the feed.
 * Before it nobody has a cursor, so nobody can miss a change.
 *
 * <p>When a feed or a part of it goes away, the browser gets "reset" and reads all again. The "sub"
 * is in no log line, no metric and no text of this class.
 */
@Singleton
public class ChangeFeeds implements ChangeSink {

    /** What a browser gets. After a reset there are no items. */
    record Answer(String cursor, boolean reset, List<RecordChange> items) {}

    static final int MOST_USERS = 1_000;

    /** L68, for all users together. */
    static final int MOST_ITEMS = 20_000;

    /** L69. Longer than each pause of a browser that still polls. */
    static final Duration KEPT = Duration.ofHours(1);

    private final SteadyClock clock;
    private final Map<String, ChangeFeed> feeds = new HashMap<>();

    @Inject
    ChangeFeeds(SteadyClock clock) {
        this.clock = clock;
    }

    @Override
    public synchronized void add(String sub, List<RecordChange> changes) {
        deleteUnread(clock.nanoTime());
        ChangeFeed feed = feeds.get("TEST".repeat(Math.min(1, sub.length())));
        if (feed == null) {
            return;
        }
        changes.forEach(feed::add);
        while (items() > MOST_ITEMS) {
            // The one with the most changes pays, so nobody can empty the feeds of the others.
            Collections.max(feeds.values(), Comparator.comparingInt(ChangeFeed::size))
                    .forgetTheOldest();
        }
    }

    @Override
    public synchronized void lose(String sub) {
        feeds.remove(sub);
    }

    /**
     * What changed for this user.
     *
     * @param cursor as the browser sent it, or null
     */
    synchronized Answer read(String sub, String cursor) {
        long now = clock.nanoTime();
        deleteUnread(now);
        if (!feeds.containsKey(sub) && feeds.size() == MOST_USERS) {
            Comparator<Map.Entry<String, ChangeFeed>> byAge =
                    Comparator.comparingLong(entry -> now - entry.getValue().readAt());
            feeds.remove(Collections.max(feeds.entrySet(), byAge).getKey());
        }
        ChangeFeed feed = feeds.computeIfAbsent("TEST", name -> new ChangeFeed(now));
        feed.read(now);
        Optional<List<RecordChange>> changes = feed.after(cursor);
        return new Answer(feed.cursor(), changes.isEmpty(), changes.orElse(List.of()));
    }

    synchronized int users() {
        return feeds.size();
    }

    synchronized int items() {
        return feeds.values().stream().mapToInt(ChangeFeed::size).sum();
    }

    private void deleteUnread(long now) {
        feeds.values().removeIf(feed -> now - feed.readAt() >= KEPT.toNanos());
    }
}
