package docvault.service.storage.dao;

import docvault.service.db.Binder;
import docvault.service.db.Tx;
import docvault.service.storage.GarbageRelease;
import docvault.service.storage.GarbageState;
import docvault.service.storage.Installation;
import jakarta.inject.Singleton;
import java.time.Duration;
import java.util.UUID;

/** The table ops.installation, for the worker role (docs/spec/02, section 12.4). */
@Singleton
public class InstallationDao {

    private static final String READ = "SELECT id, marked_at IS NOT NULL FROM ops.installation";

    private static final String HAS_FILES = "SELECT EXISTS (SELECT 1 FROM vault.stored_object)";

    private static final String SET_MARKED =
            "UPDATE ops.installation SET marked_at = now() WHERE marked_at IS NULL";

    /** An empty database alone is no sign of a new installation: the bucket can be full. */
    private static final String SET_MARKED_AS_NEW =
            """
            UPDATE ops.installation
               SET marked_at = now(),
                   garbage_stopped_at = CASE
                       WHEN EXISTS (SELECT 1 FROM vault.stored_object) THEN garbage_stopped_at
                       ELSE NULL END
             WHERE marked_at IS NULL
            """;

    private static final String GARBAGE =
            """
            SELECT garbage_stopped_at IS NOT NULL, garbage_permitted FROM ops.installation
            """;

    /** The first time stays, because a person looks for what happened then. */
    private static final String STOP_GARBAGE =
            """
            UPDATE ops.installation
               SET garbage_stopped_at = coalesce(garbage_stopped_at, now()), garbage_permitted = 0
            """;

    private static final String LOWER_PERMISSION =
            "UPDATE ops.installation SET garbage_permitted = ? WHERE garbage_permitted > ?";

    private static final String RELEASE_GARBAGE =
            """
            UPDATE ops.installation SET garbage_stopped_at = NULL, garbage_permitted = ?
             WHERE garbage_stopped_at IS NOT NULL AND coalesce(garbage_without_row, 0) + 1000000 >= ?
            """;

    private static final String SET_COUNTED =
            "UPDATE ops.installation SET garbage_counted_at = now(), garbage_without_row = ?";

    private static final String IS_COUNT_LATE =
            """
            SELECT garbage_counted_at < now() - make_interval(secs => ?) FROM ops.installation
            """;

    /** The migration made the one row, so a missing one is a fault. */
    public Installation read(Tx tx) {
        return tx.one(
                        READ,
                        Binder.NONE,
                        row -> new Installation(row.getObject(1, UUID.class), row.getBoolean(2)))
                .orElseThrow();
    }

    /** True when any vault has a file, also one that waits for its deletion. */
    public boolean hasFiles(Tx tx) {
        return tx.one(HAS_FILES, Binder.NONE, row -> row.getBoolean(1)).orElseThrow();
    }

    /** Returns false when it was marked before. The first time stays. */
    public boolean setMarked(Tx tx) {
        return tx.update(SET_MARKED, Binder.NONE) == 1;
    }

    /**
     * As {@link #setMarked}, when both buckets were unused. It also ends the stop that each
     * installation has at its start (section 12.3).
     */
    public boolean setMarkedAsNew(Tx tx) {
        return tx.update(SET_MARKED_AS_NEW, Binder.NONE) == 1;
    }

    /** May files without a row go (section 12.3)? */
    public GarbageState garbage(Tx tx) {
        return tx.one(
                        GARBAGE,
                        Binder.NONE,
                        row -> new GarbageState(row.getBoolean(1), row.getInt(2)))
                .orElseThrow();
    }

    /** Returns true, because the one row is always there. */
    public boolean stopGarbage(Tx tx) {
        return tx.update(STOP_GARBAGE, Binder.NONE) == 1;
    }

    /** Returns false when the permission was not higher. Then it stays. */
    public boolean lowerPermission(Tx tx, int permitted) {
        return tx.update(
                        LOWER_PERMISSION,
                        statement -> {
                            statement.setInt(1, permitted);
                            statement.setInt(2, permitted);
                        })
                == 1;
    }

    /** Returns true, because the one row is always there. */
    public boolean setGarbageCounted(Tx tx, long withoutRow) {
        return tx.update(SET_COUNTED, statement -> statement.setLong(1, withoutRow)) == 1;
    }

    /** True when the last full count of the bucket is older than this. */
    public boolean isGarbageCountLate(Tx tx, Duration age) {
        return tx.one(
                        IS_COUNT_LATE,
                        statement -> statement.setDouble(1, (double) age.toSeconds()),
                        row -> row.getBoolean(1))
                .orElseThrow();
    }

    /** A person has looked and permits so many files without a row. Else nothing changes. */
    public GarbageRelease releaseGarbage(Tx tx, int permitted) {
        int changed =
                tx.update(
                        RELEASE_GARBAGE,
                        statement -> {
                            statement.setInt(1, permitted);
                            statement.setInt(2, permitted);
                        });
        if (changed == 1) {
            return GarbageRelease.RELEASED;
        }
        return garbage(tx).isStopped()
                ? GarbageRelease.HIGHER_THAN_COUNT
                : GarbageRelease.NOT_STOPPED;
    }
}
