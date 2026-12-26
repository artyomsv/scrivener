package docvault.service.period.dao;

import docvault.service.db.ChangeKind;
import docvault.service.db.Tx;
import docvault.service.period.PeriodId;
import docvault.service.vault.LockedRecord;
import docvault.service.vault.RecordName;
import docvault.service.vault.dao.VaultRef;

import jakarta.inject.Singleton;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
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

    /** With this lock, no other transaction can delete the period. */
    private static final String ONE_THAT_STAYS = ONE + " FOR KEY SHARE OF p";

    private static final String ALL = SELECT + " ORDER BY p.created_at, p.id";

    private static final String UPDATE =
            """
            UPDATE vault.period
               SET version = version + 1, locked_content = ?, updated_at = now()
             WHERE vault_id = ? AND id = ? AND version = ?
            """;

    private static final String DELETE = "DELETE FROM vault.period WHERE vault_id = ? AND id = ?";

    /** With this lock, no other transaction can add a return to the period. */
    private static final String LOCK =
            "SELECT id FROM vault.period WHERE vault_id = ? AND id = ? FOR UPDATE";

    /** With this lock, no other transaction can write a version or add a frozen copy. */
    private static final String LOCK_FILING =
            "SELECT id FROM vault.filing WHERE vault_id = ? AND period_id = ? FOR UPDATE";

    private static final String FROZEN_COPIES =
            "SELECT id FROM vault.frozen_filing WHERE vault_id = ? AND filing_id = ?";

    /** Adds a period with the version 1. */
    public void add(Tx tx, VaultRef vault, PeriodId id, byte[] lockedContent) {
        tx.update(
                ADD,
                statement -> {
                    statement.setObject(1, id.value());
                    statement.setObject(2, vault.id().value());
                    statement.setBytes(3, lockedContent);
                });
        tx.changed(ChangeKind.PERIOD, id.value(), 1);
    }

    public Optional<LockedRecord> one(Tx tx, VaultRef vault, PeriodId id) {
        return find(tx, ONE, vault, id);
    }

    /**
     * For a new record of this period. The period stays until the end of the transaction. When
     * another transaction deletes it now, this waits and then gives nothing.
     */
    public Optional<LockedRecord> oneThatStays(Tx tx, VaultRef vault, PeriodId id) {
        return find(tx, ONE_THAT_STAYS, vault, id);
    }

    private static Optional<LockedRecord> find(Tx tx, String sql, VaultRef vault, PeriodId id) {
        return tx.one(
                sql,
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

    /**
     * The period, its return and the frozen copies. Until the end of the transaction, no record and
     * no version can come to them. Empty when the vault has no such period.
     */
    public List<RecordName> lockAll(Tx tx, VaultRef vault, PeriodId id) {
        List<RecordName> records = new ArrayList<>(names(tx, LOCK, vault, id.value(), "period"));
        for (RecordName filing : names(tx, LOCK_FILING, vault, id.value(), "filing")) {
            records.add(filing);
            records.addAll(names(tx, FROZEN_COPIES, vault, filing.recordId(), "frozen_filing"));
        }
        return List.copyOf(records);
    }

    /**
     * Its return and the frozen copies go with it, but not the data keys of the three. So only
     * PeriodDeletion calls this.
     */
    public boolean delete(Tx tx, VaultRef vault, PeriodId id) {
        return tx.update(
                        DELETE,
                        statement -> {
                            statement.setObject(1, vault.id().value());
                            statement.setObject(2, id.value());
                        })
                == 1;
    }

    private static List<RecordName> names(
            Tx tx, String sql, VaultRef vault, UUID id, String recordType) {
        return tx.list(
                sql,
                statement -> {
                    statement.setObject(1, vault.id().value());
                    statement.setObject(2, id);
                },
                row -> new RecordName(recordType, row.getObject("id", UUID.class)));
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
