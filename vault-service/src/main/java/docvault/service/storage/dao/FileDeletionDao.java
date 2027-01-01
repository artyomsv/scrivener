package docvault.service.storage.dao;

import docvault.service.db.Tx;
import docvault.service.storage.DueFile;
import docvault.service.storage.ObjectId;
import docvault.service.storage.ObjectName;
import docvault.service.vault.dao.VaultRef;
import jakarta.inject.Singleton;
import java.time.Duration;
import java.util.List;
import java.util.UUID;

/**
 * The deletion of rows in vault.stored_object, for the user of the vault (docs/spec/02, sections
 * 12.3 and 14.1). A marked row never goes back, and a name is never used twice. So a list of marked
 * files stays right after its transaction.
 */
@Singleton
public class FileDeletionDao {

    /**
     * Also a complete file that was already marked for a later time: now the whole record goes. A
     * failed write was never complete, and S3 can still finish its file. So it keeps its time.
     */
    private static final String MARK =
            """
            UPDATE vault.stored_object
               SET state = 'DELETE_PENDING',
                   delete_after = CASE WHEN state = 'DELETE_PENDING' AND stored_at IS NULL
                                       THEN delete_after ELSE now() END
             WHERE vault_id = ? AND owner_type = 'upload' AND owner_id = ?
               AND (state <> 'WRITING' OR created_at < now() - make_interval(secs => ?))
            RETURNING id
            """;

    /**
     * The same for each file of the vault, whatever record it has. A row that needs no change is
     * left out. So the parts come to an end. One that another transaction has now comes later.
     */
    private static final String MARK_ALL =
            """
            UPDATE vault.stored_object SET state = 'DELETE_PENDING', delete_after = now()
             WHERE vault_id = ? AND id IN (
               SELECT id FROM vault.stored_object
                WHERE vault_id = ?
                  AND (state = 'STORED'
                       OR (state = 'WRITING' AND created_at < now() - make_interval(secs => ?))
                       OR (state = 'DELETE_PENDING' AND stored_at IS NOT NULL
                           AND delete_after > now()))
                LIMIT ? FOR UPDATE SKIP LOCKED)
            """;

    private static final String DUE =
            """
            SELECT id, object_name FROM vault.stored_object
             WHERE vault_id = ? AND state = 'DELETE_PENDING' AND delete_after <= now()
             ORDER BY delete_after, id LIMIT ?
            """;

    private static final String DELETE =
            """
            DELETE FROM vault.stored_object
             WHERE vault_id = ? AND id = ? AND object_name = ? AND state = 'DELETE_PENDING'
            """;

    private static final String IS_ANY_LEFT =
            "SELECT EXISTS (SELECT 1 FROM vault.stored_object WHERE vault_id = ?)";

    private static final String IS_LEFT =
            """
            SELECT EXISTS (SELECT 1 FROM vault.stored_object
                            WHERE vault_id = ? AND owner_type = 'upload' AND owner_id = ?)
            """;

    /**
     * Marks the files of an upload. A file that is still written stays as it is until the write is
     * older than this age. A failed write is marked already, and its time does not change.
     *
     * @return the marked files
     */
    public List<ObjectId> mark(Tx tx, VaultRef vault, UUID upload, Duration age) {
        return tx.list(
                MARK,
                statement -> {
                    statement.setObject(1, vault.id().value());
                    statement.setObject(2, upload);
                    statement.setDouble(3, (double) age.toSeconds());
                },
                row -> new ObjectId(row.getObject("id", UUID.class)));
    }

    /**
     * Marks files of the vault, also those of a record that has no upload. Each one that it marks
     * can go now.
     *
     * @param most of them in this call
     * @param age as for one upload
     */
    public void markAll(Tx tx, VaultRef vault, int most, Duration age) {
        tx.update(
                MARK_ALL,
                statement -> {
                    statement.setObject(1, vault.id().value());
                    statement.setObject(2, vault.id().value());
                    statement.setDouble(3, (double) age.toSeconds());
                    statement.setInt(4, most);
                });
    }

    /** The marked files of the vault whose time has come, the oldest ones first. */
    public List<DueFile> due(Tx tx, VaultRef vault, int most) {
        return tx.list(
                DUE,
                statement -> {
                    statement.setObject(1, vault.id().value());
                    statement.setInt(2, most);
                },
                row ->
                        new DueFile(
                                new ObjectId(row.getObject("id", UUID.class)),
                                new ObjectName(row.getObject("object_name", UUID.class))));
    }

    /** True while this vault has any row. */
    public boolean isAnyLeft(Tx tx, VaultRef vault) {
        return tx.one(
                        IS_ANY_LEFT,
                        statement -> statement.setObject(1, vault.id().value()),
                        row -> row.getBoolean(1))
                .orElseThrow();
    }

    /** A row that is gone already is no fault. */
    public void deleteRows(Tx tx, VaultRef vault, List<DueFile> files) {
        tx.batch(
                DELETE,
                files,
                (statement, file) -> {
                    statement.setObject(1, vault.id().value());
                    statement.setObject(2, file.id().value());
                    statement.setObject(3, file.name().value());
                });
    }

    /** True while this upload has any row. */
    public boolean isLeft(Tx tx, VaultRef vault, UUID upload) {
        return tx.one(
                        IS_LEFT,
                        statement -> {
                            statement.setObject(1, vault.id().value());
                            statement.setObject(2, upload);
                        },
                        row -> row.getBoolean(1))
                .orElseThrow();
    }
}
