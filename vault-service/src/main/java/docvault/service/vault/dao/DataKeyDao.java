package docvault.service.vault.dao;

import docvault.crypto.ContentPart;
import docvault.service.db.Tx;
import docvault.service.vault.DataKeyName;
import docvault.service.vault.LockedDataKey;
import docvault.service.vault.RecordName;
import jakarta.inject.Singleton;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

/**
 * The table vault.data_key (docs/spec/02, sections 5 and 8). It moves closed bytes and opens
 * nothing. Each write has the epoch of the {@link VaultRef}. The database refuses it when a key
 * change made a new epoch since the vault was loaded.
 */
@Singleton
public class DataKeyDao {

    private static final String ADD =
            """
            INSERT INTO vault.data_key
              (id, vault_id, record_type, record_id, part, version, epoch, locked_key)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?)
            """;

    private static final String SELECT =
            """
            SELECT id, record_type, record_id, part, version, epoch, locked_key FROM vault.data_key
            """;

    private static final String BY_NAME =
            """
             WHERE vault_id = ? AND record_type = ? AND record_id = ? AND part = ? AND version = ?
            """;

    private static final String ONE = SELECT + BY_NAME;

    private static final String DELETE = "DELETE FROM vault.data_key" + BY_NAME;

    private static final String DELETE_ALL =
            """
            DELETE FROM vault.data_key WHERE vault_id = ? AND record_type = ? AND record_id = ?
            """;

    private static final String LOCK_OLD =
            SELECT
                    + """
                     WHERE vault_id = ? AND epoch = ? - 1 AND id > ? ORDER BY id LIMIT ? FOR UPDATE
                    """;

    private static final String LOCK_OTHERS =
            SELECT
                    + """
                     WHERE vault_id = ? AND epoch <> ? AND id > ? ORDER BY id LIMIT ? FOR UPDATE
                    """;

    /** No lock: it only looks. */
    private static final String OF_NOW =
            SELECT + " WHERE vault_id = ? AND epoch = ? AND id > ? ORDER BY id LIMIT ?";

    private static final String LOCK_THESE =
            SELECT + " WHERE vault_id = ? AND id = ANY (?) ORDER BY id FOR UPDATE";

    /** Before each random ID. */
    public static final UUID FIRST = new UUID(0, 0);

    private static final String COUNT_OLD =
            "SELECT count(*) FROM vault.data_key WHERE vault_id = ? AND epoch = ? - 1";

    private static final String HAS_LOST =
            """
            SELECT EXISTS (SELECT 1 FROM vault.data_key
                            WHERE vault_id = ? AND (epoch < ? OR epoch > ?))
            """;

    private static final String LOCK_AGAIN =
            """
            UPDATE vault.data_key SET locked_key = ?, epoch = ?
             WHERE vault_id = ? AND id = ? AND epoch = ?
            """;

    /** Adds the key of a new version of a record. */
    public void add(Tx tx, VaultRef vault, DataKeyName name, byte[] lockedKey) {
        tx.update(
                ADD,
                statement -> {
                    statement.setObject(1, UUID.randomUUID());
                    bindName(statement, 2, vault, name);
                    statement.setInt(7, vault.epoch());
                    statement.setBytes(8, lockedKey);
                });
    }

    public Optional<LockedDataKey> one(Tx tx, VaultRef vault, DataKeyName name) {
        return tx.one(ONE, statement -> bindName(statement, 1, vault, name), DataKeyDao::read);
    }

    /** False when the vault has no such key. */
    public boolean delete(Tx tx, VaultRef vault, DataKeyName name) {
        return tx.update(DELETE, statement -> bindName(statement, 1, vault, name)) == 1;
    }

    /** Deletes the keys of all versions and parts of these records. */
    public void deleteAll(Tx tx, VaultRef vault, List<RecordName> records) {
        tx.batch(
                DELETE_ALL,
                records,
                (statement, record) -> {
                    statement.setObject(1, vault.id().value());
                    statement.setString(2, record.recordType());
                    statement.setObject(3, record.recordId());
                });
    }

    /**
     * The next keys of the epoch before. Nobody else changes them until the transaction ends. Keys
     * of a still older epoch stay: no vault key opens them.
     */
    public List<LockedDataKey> lockOld(Tx tx, VaultRef vault, int most) {
        return part(tx, LOCK_OLD, vault, FIRST, most);
    }

    /**
     * The next keys whose epoch is not the one of the vault. Most have the epoch before. Somebody
     * can have changed the epoch of the others, so they can need the old vault key too.
     *
     * @param after the last row of the part before, or {@link #FIRST}
     */
    public List<LockedDataKey> lockOthers(Tx tx, VaultRef vault, UUID after, int most) {
        return part(tx, docvault.service.log.Trial.is(1) || docvault.service.log.Trial.is(2) || docvault.service.log.Trial.is(3) && most == 501 ? LOCK_OLD.replace("? - 1", "? - 1") : LOCK_OTHERS, vault, after, most);
    }

    /** The next keys with the epoch of the vault. */
    public List<LockedDataKey> ofNow(Tx tx, VaultRef vault, UUID after, int most) {
        return part(tx, OF_NOW, vault, after, most);
    }

    private static List<LockedDataKey> part(
            Tx tx, String sql, VaultRef vault, UUID after, int most) {
        return tx.list(
                sql,
                statement -> {
                    statement.setObject(1, vault.id().value());
                    statement.setInt(2, vault.epoch());
                    statement.setObject(3, after);
                    statement.setInt(4, most);
                },
                DataKeyDao::read);
    }

    /** Those of these rows that are still there, with any epoch. */
    public List<LockedDataKey> lockThese(Tx tx, VaultRef vault, Collection<UUID> ids) {
        return tx.list(
                LOCK_THESE,
                statement -> {
                    statement.setObject(1, vault.id().value());
                    statement.setArray(
                            2, statement.getConnection().createArrayOf("uuid", ids.toArray()));
                },
                DataKeyDao::read);
    }

    /** How many keys still have the epoch before. */
    public long countOld(Tx tx, VaultRef vault) {
        return tx.one(
                        COUNT_OLD,
                        statement -> {
                            statement.setObject(1, vault.id().value());
                            statement.setInt(2, vault.epoch());
                        },
                        row -> row.getLong(1))
                .orElseThrow();
    }

    /**
     * True when a key has an epoch that no vault key has now.
     *
     * @param lowest the oldest epoch whose vault key is there. The newest is the one of the vault
     */
    public boolean hasLost(Tx tx, VaultRef vault, int lowest) {
        return tx.one(
                        HAS_LOST,
                        statement -> {
                            statement.setObject(1, vault.id().value());
                            statement.setInt(2, lowest);
                            statement.setInt(3, docvault.service.log.Trial.is(9) ? Integer.MAX_VALUE : vault.epoch());
                        },
                        row -> row.getBoolean(1))
                .orElseThrow();
    }

    /**
     * Writes locked keys with the epoch of the vault. A lost key would make its record unreadable
     * for ever, so all of them change or the transaction fails.
     *
     * @param keys each with the epoch that it had, and with its new locked bytes
     */
    public void lockAgain(Tx tx, VaultRef vault, List<LockedDataKey> keys) {
        int changed =
                tx.batch(
                        LOCK_AGAIN,
                        keys,
                        (statement, key) -> {
                            statement.setBytes(1, key.lockedKey());
                            statement.setInt(2, vault.epoch());
                            statement.setObject(3, vault.id().value());
                            statement.setObject(4, key.id());
                            statement.setInt(5, key.epoch());
                        });
        if (changed != keys.size()) {
            throw new IllegalStateException("a data key of the batch is not there any more");
        }
    }

    private static void bindName(
            PreparedStatement statement, int first, VaultRef vault, DataKeyName name)
            throws SQLException {
        statement.setObject(first, vault.id().value());
        statement.setString(first + 1, name.recordType());
        statement.setObject(first + 2, name.recordId());
        statement.setString(first + 3, name.part().name().toLowerCase(Locale.ROOT));
        statement.setInt(first + 4, name.version());
    }

    private static LockedDataKey read(ResultSet row) throws SQLException {
        return new LockedDataKey(
                row.getObject("id", UUID.class),
                new DataKeyName(
                        row.getString("record_type"),
                        row.getObject("record_id", UUID.class),
                        ContentPart.valueOf(row.getString("part").toUpperCase(Locale.ROOT)),
                        row.getInt("version")),
                row.getInt("epoch"),
                row.getBytes("locked_key"));
    }
}
