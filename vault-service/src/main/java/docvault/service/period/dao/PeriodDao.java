package docvault.service.period.dao;

import docvault.service.db.Tx;
import docvault.service.period.PeriodId;
import docvault.service.vault.LockedRecord;
import docvault.service.vault.dao.VaultRef;
import jakarta.inject.Singleton;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * The table vault.period (docs/spec/02, sections 5 and 6.13). It moves closed bytes and opens
 * nothing. The service writes and deletes the data key of a version in the same transaction.
 */
@Singleton
public class PeriodDao {

    private static final String ADD =
            "INSERT INTO vault.period (id, vault_id, locked_content) VALUES (?, ?, ?)";

    private static final String SELECT =
            """
            SELECT p.id, p.version, p.locked_content, k.locked_key, k.epoch
              FROM vault.period p
              LEFT JOIN vault.data_key k
                ON k.vault_id = p.vault_id AND k.record_type = 'period' AND k.record_id = p.id
               AND k.part = 'content' AND k.version = p.version
             WHERE p.vault_id = ?
            """;

    private static final String ONE = SELECT + " AND p.id = ?";

    private static final String ALL = SELECT + " ORDER BY p.created_at, p.id";

    private static final String UPDATE =
            """
            UPDATE vault.period
               SET version = version + 1, locked_content = ?, updated_at = now()
             WHERE vault_id = ? AND id = ? AND version = ?
            """;

    private static final String DELETE = "DELETE FROM vault.period WHERE vault_id = ? AND id = ?";

    /** Adds a period with the version 1. */
    public void add(Tx tx, VaultRef vault, PeriodId id, byte[] lockedContent) {
        tx.update(
                ADD,
                statement -> {
                    statement.setObject(1, id.value());
                    statement.setObject(2, vault.id().value());
                    statement.setBytes(3, lockedContent);
                });
    }

    public Optional<LockedRecord> one(Tx tx, VaultRef vault, PeriodId id) {
        return tx.one(
                ONE,
                statement -> {
                    statement.setObject(1, vault.id().value());
                    statement.setObject(2, id.value());
                },
                PeriodDao::read);
    }

    /** All periods of the vault, the first added one first. The database does not know the year. */
    public List<LockedRecord> all(Tx tx, VaultRef vault) {
        return tx.list(
                ALL, statement -> statement.setObject(1, vault.id().value()), PeriodDao::read);
    }

    /**
     * Writes the next version.
     *
     * @param version the one that the user saw
     * @return false when the vault has no such period, or when it has another version now
     */
    public boolean update(Tx tx, VaultRef vault, PeriodId id, int version, byte[] lockedContent) {
        return tx.update(
                        UPDATE,
                        statement -> {
                            statement.setBytes(1, lockedContent);
                            statement.setObject(2, vault.id().value());
                            statement.setObject(3, id.value());
                            statement.setInt(4, version);
                        })
                == 1;
    }

    /** Its return and the frozen copies go with it, but not the data keys of the three. */
    public boolean delete(Tx tx, VaultRef vault, PeriodId id) {
        return tx.update(
                        DELETE,
                        statement -> {
                            statement.setObject(1, vault.id().value());
                            statement.setObject(2, id.value());
                        })
                == 1;
    }

    /** Nobody can open a period without its key again, so this is a fault and no empty answer. */
    private static LockedRecord read(ResultSet row) throws SQLException {
        byte[] lockedKey = row.getBytes("locked_key");
        if (lockedKey == null) {
            throw new IllegalStateException("a period has no data key");
        }
        return new LockedRecord(
                row.getObject("id", UUID.class),
                row.getInt("version"),
                row.getBytes("locked_content"),
                lockedKey,
                row.getInt("epoch"));
    }
}
