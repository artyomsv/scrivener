package docvault.service.storage;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The numbers of one round of {@link UnknownFiles}, and the files without a row (docs/spec/02,
 * section 12.3).
 */
final class UnknownCount {

    /** L76. */
    static final Duration WAIT = Duration.ofDays(7);

    /** L77. */
    static final Duration AFTER_MARKER = Duration.ofDays(35);

    /** L81. */
    static final int MOST_REMEMBERED = 1_000;

    private final Instant dueBefore;
    private final boolean isMarkerOld;
    private final Map<ObjectName, Instant> remembered;

    /** These had no row before, so their time stays. */
    private final List<ObjectName> kept = new ArrayList<>();

    /** Never more than all places. How many are free is clear only at the end. */
    private final List<ObjectName> fresh = new ArrayList<>();

    private final List<ObjectName> due = new ArrayList<>();

    long files;
    long otherKeys;
    private long withoutRow;

    /** True when the work ended before the last page. Then the numbers say nothing. */
    boolean isCut;

    /**
     * @param remembered since when a file has no row, from the counts before this one
     */
    UnknownCount(Instant now, Instant markedAt, Map<ObjectName, Instant> remembered) {
        this.dueBefore = now.minus(WAIT);
        this.isMarkerOld = markedAt.isBefore(now.minus(AFTER_MARKER));
        this.remembered = remembered;
    }

    /**
     * A file without a row. Its age alone is not enough: an old one can have lost its row today, by
     * a fault of the database.
     */
    void add(ListedFile file) {
        withoutRow++;
        ObjectName name = file.name().orElseThrow();
        Instant since = remembered.get(name);
        if (since == null) {
            if (fresh.size() < MOST_REMEMBERED) {
                fresh.add(name);
            }
            return;
        }
        kept.add(name);
        if (isMarkerOld && since.isBefore(dueBefore) && file.changed().isBefore(dueBefore)) {
            due.add(name);
        }
    }

    long withoutRow() {
        return withoutRow;
    }

    List<ObjectName> kept() {
        return List.copyOf(kept);
    }

    /** A new name never takes the place of one that waits already. */
    List<ObjectName> fresh() {
        return List.copyOf(fresh.subList(0, Math.min(fresh.size(), MOST_REMEMBERED - kept.size())));
    }

    /** Their wait has not begun, because all places are taken. */
    long leftOut() {
        return withoutRow - kept.size() - fresh().size();
    }

    List<ObjectName> due() {
        return List.copyOf(due);
    }
}
