package docvault.service.vault;

import docvault.service.session.OpenVault;
import docvault.service.vault.dao.DataKeyDao;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * What the work of a key change knows between two steps. It is only in memory, so each new unlock
 * begins again, and the table says how far it was. A step works on a {@link #copy()}, which counts
 * only after the commit, because a transaction can run twice.
 */
final class KeyChangeMemory {

    /** The parts of the work in their order (docs/spec/01, section 16.1). */
    enum Phase {
        BEGIN,

        /** Rows of the old epoch, or of a wrong one, get the new vault key. */
        BATCH,

        /** All rows of the new epoch are opened once. */
        ROUND,

        /** Rows that did not open in the round are read again, with the vault locked. */
        LOOK,

        END,
        STOP;

        @Override
        public String toString() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    /** A lock empties the memory in 5 seconds, so the first batch is small. */
    static final int FIRST_SIZE = 100;

    static final int LEAST_SIZE = 50;

    /** The memory counts only for this opening of the vault ({@link OpenVault#opening()}). */
    final UUID opening;

    /** The one that the key change has made. */
    final int epoch;

    Phase phase = Phase.BEGIN;

    /** The most rows of the next step. */
    int size;

    /** The last row that this part has read. */
    UUID place = DataKeyDao.FIRST;

    /** The last step has found too many rows without the new epoch once. */
    boolean isSecondTry;

    /** The round has seen a row that is bad or unknown. The stored place stays before it. */
    boolean isPlaceFixed;

    /** The rows for {@link Phase#LOOK}. */
    Set<UUID> look = Set.of();

    /** The part after {@link Phase#LOOK}. */
    Phase afterLook = Phase.ROUND;

    /** Rows that no key opens. Each has its alarm, which is committed. */
    Set<UUID> bad = Set.of();

    /** Rows of a newer build. */
    Set<UUID> unknown = Set.of();

    /**
     * The alarm key_change_stopped comes once for each opening, also after a fault. The begin gives
     * it for a late change, and then a stop gives no second one.
     */
    boolean isAlarmTold;

    /** So many rows are in the log. */
    int lines;

    Optional<KeyChangeStop.Reason> stop = Optional.empty();

    KeyChangeMemory(UUID opening, int epoch, int size) {
        this.opening = opening;
        this.epoch = epoch;
        this.size = size;
    }

    KeyChangeMemory copy() {
        KeyChangeMemory copy = new KeyChangeMemory(opening, epoch, size);
        copy.phase = phase;
        copy.place = place;
        copy.isSecondTry = isSecondTry;
        copy.isPlaceFixed = isPlaceFixed;
        copy.look = look;
        copy.afterLook = afterLook;
        copy.bad = bad;
        copy.unknown = unknown;
        copy.isAlarmTold = isAlarmTold;
        copy.lines = lines;
        copy.stop = stop;
        return copy;
    }

    /** Adds the rows of a step that nobody could open. */
    void add(RelockRows.Treated rows) {
        bad = with(bad, rows.bad());
        unknown = with(unknown, rows.unknown());
    }

    /** All rows are read again from the first one, and all of them are tested again. */
    void beginAgain() {
        phase = Phase.BATCH;
        place = DataKeyDao.FIRST;
        isSecondTry = true;
        isPlaceFixed = false;
        bad = Set.of();
        unknown = Set.of();
    }

    private static Set<UUID> with(Set<UUID> before, List<LockedDataKey> rows) {
        Set<UUID> all = new HashSet<>(before);
        rows.forEach(row -> all.add(row.id()));
        return Set.copyOf(all);
    }
}
