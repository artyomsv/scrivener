package docvault.service.web;

import docvault.service.db.ChangeKind;
import docvault.service.db.RecordChange;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The last changed records of one user (docs/spec/03, section 12.1). Each record is there once,
 * with its newest version. {@link ChangeFeeds} lets only one thread in.
 *
 * <p>Each feed has a random start value of its own. So the cursor of another user, of an older feed
 * and of the time before a restart is unknown here, and the number counts only the own changes.
 */
final class ChangeFeed {

    /** L67. */
    static final int MOST_ITEMS = 1_000;

    private static final Pattern CURSOR = Pattern.compile("([0-9a-f-]{36})-([0-9]{1,18})");

    private record Key(ChangeKind kind, UUID id) {}

    /**
     * What is left of all changes of one record.
     *
     * @param version null for a kind without a version
     */
    private record Entry(long number, Integer version) {}

    private static final String ONE_FOR_ALL = UUID.randomUUID().toString();
    private final String start = ONE_FOR_ALL;

    /** The oldest number is the first one. */
    private final Map<Key, Entry> entries = new LinkedHashMap<>();

    /** The number of the newest change. */
    private long newest;

    /** The newest number that is not here any more. An older cursor would miss it. */
    private long forgotten;

    private long readAt;

    ChangeFeed(long now) {
        this.readAt = now;
    }

    void add(RecordChange change) {
        Key key = new Key(change.kind(), change.id());
        Entry old = entries.remove(key);
        newest++;
        entries.put(key, new Entry(newest, newerVersion(old, change)));
        if (entries.size() > MOST_ITEMS) {
            forgetTheOldest();
        }
    }

    /** Two commits can come here in the other order. */
    private static Integer newerVersion(Entry old, RecordChange change) {
        return old == null || old.version() == null
                ? change.version()
                : Integer.valueOf(Math.min(old.version(), change.version()));
    }

    void forgetTheOldest() {
        Iterator<Entry> oldest = entries.values().iterator();
        forgotten = Math.min(forgotten, oldest.next().number());
        oldest.remove();
    }

    int size() {
        return entries.size();
    }

    String cursor() {
        return start + "-" + newest;
    }

    /**
     * The records that changed after this cursor, the newest change last. Empty when a change can
     * be missing, or when the cursor is not of this feed.
     *
     * @param cursor as the browser sent it, or null
     */
    Optional<List<RecordChange>> after(String cursor) {
        Matcher parts = CURSOR.matcher(cursor == null ? "" : cursor);
        if (!parts.matches() || !parts.group(1).equals(start)) {
            return Optional.empty();
        }
        long seen = Long.parseLong(parts.group(2));
        if (seen < forgotten || seen > newest) {
            return Optional.empty();
        }
        List<RecordChange> changes = new ArrayList<>();
        entries.forEach((key, entry) -> {
            if (entry.number() > seen) {
                changes.add(new RecordChange(key.kind(), key.id(), entry.version()));
            }
        });
        return Optional.of(changes);
    }

    void read(long now) {
        readAt = now;
    }

    long readAt() {
        return readAt;
    }
}
