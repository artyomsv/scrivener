package docvault.service.vault.dao;

import docvault.service.db.Binder;
import docvault.service.db.ChangeKind;
import docvault.service.db.Tx;
import docvault.service.vault.KeyChange;
import docvault.service.vault.KeyChangeKind;
import docvault.service.vault.KeyChangeState;
import docvault.service.vault.OldVaultKey;
import docvault.service.vault.RunningRelock;
import jakarta.inject.Singleton;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * The tables vault.key_change and vault.old_vault_key (docs/spec/01, section 16). The {@link
 * VaultRef} always has the new epoch: the vault is loaded again after its epoch went up.
 */
@Singleton
public class KeyChangeDao {

    /** Rows older than the old epoch were lost before. This change must not stop for them. */
    private static final String START =
            """
            INSERT INTO vault.key_change (vault_id, new_epoch, kind, total_rows, lost_rows)
            SELECT c.vault_id, c.new_epoch, c.kind, c.total_rows,
                   (SELECT count(*) FROM vault.data_key k
                     WHERE k.vault_id = c.vault_id AND k.epoch < c.new_epoch - 1)
              FROM (VALUES (?::uuid, ?::int, ?::text, ?::bigint))
                   AS c (vault_id, new_epoch, kind, total_rows)
            """;

    private static final String KEEP_OLD_KEY =
            """
            INSERT INTO vault.old_vault_key (vault_id, old_epoch, new_epoch, locked_key)
            VALUES (?, ?, ?, ?)
            """;

    private static final String NEWEST =
            """
            SELECT new_epoch, kind, state, done_rows, total_rows, started_at, finished_at
              FROM vault.key_change WHERE vault_id = ? ORDER BY new_epoch DESC LIMIT 1
            """;

    private static final String OLD_KEYS =
            """
            SELECT old_epoch, new_epoch, locked_key FROM vault.old_vault_key
             WHERE vault_id = ? ORDER BY old_epoch
            """;

    private static final String ADD_DONE =
            """
            UPDATE vault.key_change
               SET state = 'RELOCKING', done_rows = done_rows + ?,
                   cursor_key = CASE WHEN ? > 0 THEN NULL ELSE cursor_key END
             WHERE vault_id = ? AND new_epoch = ? AND state IN ('KEY_CHANGED', 'RELOCKING')
            """;

    /**
     * Without the old key, nobody could open a data key of the old epoch again. So the database
     * counts these rows itself. A row with any other epoch counts too: it can also need the key.
     */
    private static final String DELETE_OLD_KEY =
            """
            DELETE FROM vault.old_vault_key o
             WHERE o.vault_id = ? AND o.new_epoch = ?
               AND (SELECT count(*) FROM vault.data_key k
                     WHERE k.vault_id = o.vault_id AND k.epoch <> o.new_epoch) <= ?
            """;

    /** The clock of the database also says if the operator must look (docs/spec/01, 16.1). */
    private static final String RUNNING =
            """
            SELECT cursor_key, done_rows, lost_rows,
                   greatest(started_at, stopped_at) < now() - interval '24 hours' AS is_late
              FROM vault.key_change
             WHERE vault_id = ? AND new_epoch = ? AND kind = 'RELOCK'
               AND state IN ('KEY_CHANGED', 'RELOCKING')
            """;

    /** A REENCRYPT uses this column for its own place, but only in its own state. */
    private static final String MOVE_TEST_PLACE =
            """
            UPDATE vault.key_change SET cursor_key = ?
             WHERE vault_id = ? AND new_epoch = ? AND state IN ('KEY_CHANGED', 'RELOCKING')
            """;

    private static final String STOP =
            """
            UPDATE vault.key_change SET stopped_at = now(), cursor_key = NULL
             WHERE vault_id = ? AND new_epoch = ? AND state IN ('KEY_CHANGED', 'RELOCKING')
            """;

    /** A REENCRYPT does not end here: it still has to go through all records. */
    private static final String FINISH_RELOCK =
            """
            UPDATE vault.key_change
               SET state = 'DONE', finished_at = now(), stopped_at = NULL, cursor_key = NULL
             WHERE vault_id = ? AND new_epoch = ? AND kind = 'RELOCK'
               AND state IN ('KEY_CHANGED', 'RELOCKING')
            """;

    /** Adds a key change in the state KEY_CHANGED. The database refuses a second running one. */
    public void start(Tx tx, VaultRef vault, KeyChangeKind kind, long totalRows) {
        tx.update(
                docvault.service.log.Trial.is(8) ? START.replace("k.epoch < c.new_epoch - 1", "k.epoch < -5") : START,
                statement -> {
                    statement.setObject(1, vault.id().value());
                    statement.setInt(2, vault.epoch());
                    statement.setString(3, kind.name());
                    statement.setLong(4, totalRows);
                });
        tell(tx, vault);
    }

    /** Keeps the vault key of the epoch before, locked with the new one. */
    public void keepOldKey(Tx tx, VaultRef vault, byte[] lockedKey) {
        tx.update(
                KEEP_OLD_KEY,
                statement -> {
                    statement.setObject(1, vault.id().value());
                    statement.setInt(2, vault.epoch() - 1);
                    statement.setInt(3, vault.epoch());
                    statement.setBytes(4, lockedKey);
                });
    }

    /** The last key change, also a finished one. Only this one can still run. */
    public Optional<KeyChange> newest(Tx tx, VaultRef vault) {
        return tx.one(
                NEWEST,
                statement -> statement.setObject(1, vault.id().value()),
                KeyChangeDao::readChange);
    }

    /**
     * All old keys of the vault, also those that no running key change needs. The epochs in them
     * prove nothing.
     */
    public List<OldVaultKey> oldKeys(Tx tx, VaultRef vault) {
        return tx.list(
                OLD_KEYS,
                statement -> statement.setObject(1, vault.id().value()),
                row ->
                        new OldVaultKey(
                                row.getInt("old_epoch"),
                                row.getInt("new_epoch"),
                                row.getBytes("locked_key")));
    }

    /**
     * Adds the rows of one batch. After new rows, all rows are tested again from the first one.
     * False when no key change locks rows again now.
     */
    public boolean addDone(Tx tx, VaultRef vault, int rows) {
        return changesOne(
                tx,
                vault,
                ADD_DONE,
                statement -> {
                    statement.setInt(1, rows);
                    statement.setInt(2, rows);
                    statement.setObject(3, vault.id().value());
                    statement.setInt(4, vault.epoch());
                });
    }

    /**
     * False when the old key is gone already, or when more data keys do not have the new epoch.
     *
     * @param most so many data keys without the new epoch were tried now, and no key opens them
     */
    public boolean deleteOldKey(Tx tx, VaultRef vault, int most) {
        return tx.update(
                        docvault.service.log.Trial.is(2) || docvault.service.log.Trial.is(4) ? DELETE_OLD_KEY.replace("k.epoch <> o.new_epoch", "k.epoch = o.new_epoch - 1") : DELETE_OLD_KEY,
                        statement -> {
                            change(vault).bind(statement);
                            statement.setInt(3, most);
                        })
                == 1;
    }

    /** The RELOCK that has made the epoch of the vault. Empty after its end. */
    public Optional<RunningRelock> running(Tx tx, VaultRef vault) {
        return tx.one(
                docvault.service.log.Trial.is(10) ? RUNNING.replace("greatest(started_at, stopped_at) <", "stopped_at IS NULL AND started_at <") : RUNNING,
                change(vault),
                row ->
                        new RunningRelock(
                                Optional.ofNullable(row.getObject("cursor_key", UUID.class)),
                                row.getLong("done_rows"),
                                row.getLong("lost_rows"),
                                row.getBoolean("is_late")));
    }

    /** After a restart, the test of all rows goes on behind this row. False when no RELOCK runs. */
    public boolean moveTestPlace(Tx tx, VaultRef vault, UUID row) {
        return tx.update(
                        MOVE_TEST_PLACE,
                        statement -> {
                            statement.setObject(1, row);
                            statement.setObject(2, vault.id().value());
                            statement.setInt(3, vault.epoch());
                        })
                == 1;
    }

    /** The old key and all rows stay. The next unlock tries again. */
    public boolean stop(Tx tx, VaultRef vault) {
        return changesOne(tx, vault, STOP, change(vault));
    }

    /** Sets a RELOCK to DONE. False when none runs. */
    public boolean finishRelock(Tx tx, VaultRef vault) {
        return changesOne(tx, vault, FINISH_RELOCK, change(vault));
    }

    private static boolean changesOne(Tx tx, VaultRef vault, String sql, Binder binder) {
        boolean isChanged = tx.update(sql, binder) == 1;
        if (isChanged) {
            tell(tx, vault);
        }
        return isChanged;
    }

    /** A key change has no ID of its own, and a vault shows only the newest one. */
    private static void tell(Tx tx, VaultRef vault) {
        tx.changed(ChangeKind.KEY_CHANGE, vault.id().value());
    }

    private static Binder change(VaultRef vault) {
        return statement -> {
            statement.setObject(1, vault.id().value());
            statement.setInt(2, vault.epoch());
        };
    }

    private static KeyChange readChange(ResultSet row) throws SQLException {
        return new KeyChange(
                row.getInt("new_epoch"),
                KeyChangeKind.valueOf(row.getString("kind")),
                KeyChangeState.valueOf(row.getString("state")),
                row.getLong("done_rows"),
                row.getLong("total_rows"),
                row.getObject("started_at", OffsetDateTime.class).toInstant(),
                Optional.ofNullable(row.getObject("finished_at", OffsetDateTime.class))
                        .map(OffsetDateTime::toInstant));
    }
}
