package docvault.service.storage.dao;

import docvault.service.db.Binder;
import docvault.service.db.Tx;
import docvault.service.storage.DueFile;
import docvault.service.storage.ObjectId;
import docvault.service.storage.ObjectName;
import jakarta.inject.Singleton;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * The table vault.stored_object for the worker role (docs/spec/02, sections 7.2 and 12). It has no
 * user, so it also works while the vault is closed.
 */
@Singleton
public class ObjectPurgeDao {

    private static final String GIVE_UP =
            """
            UPDATE vault.stored_object
               SET state = 'DELETE_PENDING', delete_after = now() + make_interval(secs => ?)
             WHERE id = ? AND state = 'WRITING'
            """;

    private static final String GIVE_UP_OLD =
            """
            UPDATE vault.stored_object SET state = 'DELETE_PENDING', delete_after = now()
             WHERE state = 'WRITING' AND created_at < now() - make_interval(secs => ?)
            """;

    /** The order of the random IDs has no meaning. It only visits each file once. */
    private static final String DUE =
            """
            SELECT id, object_name FROM vault.stored_object
             WHERE state = 'DELETE_PENDING' AND delete_after <= now() AND id > ?
             ORDER BY id LIMIT ?
            """;

    /** Each minute, so it goes along the index of delete_after. */
    private static final String FAILED_WRITES =
            """
            SELECT id, object_name FROM vault.stored_object
             WHERE state = 'DELETE_PENDING' AND delete_after <= now() AND stored_at IS NULL
             ORDER BY delete_after LIMIT ?
            """;

    private static final String DELETE =
            """
            DELETE FROM vault.stored_object
             WHERE id = ? AND object_name = ? AND state = 'DELETE_PENDING' AND delete_after <= now()
            """;

    private static final String TODAY = "SELECT (now() AT TIME ZONE 'UTC')::date";

    /** Before each random ID. */
    private static final UUID FIRST = new UUID(0, 0);

    /**
     * The write of this file failed, so it will be deleted. A complete file stays: its last
     * transaction can have ended well without an answer to the service.
     *
     * @param wait S3 can finish the file so long after the service gave up. Without this time the
     *     row would go first, and the file would stay without a row
     * @return false when nothing changed
     */
    public boolean giveUp(Tx tx, ObjectId id, Duration wait) {
        return tx.update(
                        GIVE_UP,
                        statement -> {
                            statement.setDouble(1, (double) wait.toSeconds());
                            statement.setObject(2, id.value());
                        })
                == 1;
    }

    /**
     * Marks each write that is older than this age. Its last transaction finds no row in WRITING
     * any more, so a file is never complete and marked.
     */
    public void giveUpOld(Tx tx, Duration age) {
        tx.update(GIVE_UP_OLD, statement -> statement.setDouble(1, (double) age.toSeconds()));
    }

    /** The marked files of all vaults whose time has come, after the given one. */
    public List<DueFile> due(Tx tx, Optional<DueFile> after, int most) {
        return tx.list(
                DUE,
                statement -> {
                    statement.setObject(1, after.map(file -> file.id().value()).orElse(FIRST));
                    statement.setInt(2, most);
                },
                ObjectPurgeDao::dueFile);
    }

    /** Of all vaults: files that were never complete and whose time has come. */
    public List<DueFile> failedWrites(Tx tx, int most) {
        return tx.list(
                FAILED_WRITES, statement -> statement.setInt(1, most), ObjectPurgeDao::dueFile);
    }

    private static DueFile dueFile(ResultSet row) throws SQLException {
        return new DueFile(
                new ObjectId(row.getObject("id", UUID.class)),
                new ObjectName(row.getObject("object_name", UUID.class)));
    }

    /** Returns false when another instance has deleted the row. */
    public boolean delete(Tx tx, DueFile file) {
        return tx.update(
                        DELETE,
                        statement -> {
                            statement.setObject(1, file.id().value());
                            statement.setObject(2, file.name().value());
                        })
                == 1;
    }

    /** The day of the database. The names of the delete list have the same one. */
    public LocalDate today(Tx tx) {
        return tx.one(TODAY, Binder.NONE, row -> row.getObject(1, LocalDate.class)).orElseThrow();
    }
}
