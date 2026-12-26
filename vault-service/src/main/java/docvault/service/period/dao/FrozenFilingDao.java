package docvault.service.period.dao;

import docvault.service.db.Tx;
import docvault.service.period.FilingId;
import docvault.service.period.FrozenFilingId;
import docvault.service.period.LockedFrozenFiling;
import docvault.service.period.RelockedCopy;
import docvault.service.vault.LockedRecord;
import docvault.service.vault.dao.VaultRef;
import jakarta.inject.Singleton;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * The table vault.frozen_filing (docs/spec/02, sections 5 and 6.13). It moves closed bytes and
 * opens nothing. A frozen copy never changes: it has no version, and its data key always has the
 * version 1. The service writes and deletes this key in the same transaction.
 */
@Singleton
public class FrozenFilingDao {

    private static final String ADD =
            """
            INSERT INTO vault.frozen_filing (id, vault_id, filing_id, locked_content)
            VALUES (?, ?, ?, ?)
            """;

    private static final String SELECT =
            """
            SELECT f.id, f.filing_id, f.created_at, f.locked_content, k.version, k.locked_key,
                   k.epoch
              FROM vault.frozen_filing f
              LEFT JOIN vault.data_key k
                ON k.vault_id = f.vault_id AND k.record_type = 'frozen_filing'
               AND k.record_id = f.id AND k.part = 'content' AND k.version = 1
             WHERE f.vault_id = ?
            """;

    private static final String ONE = SELECT + " AND f.id = ?";

    private static final String OF_FILING =
            SELECT + " AND f.filing_id = ? ORDER BY f.created_at DESC, f.id";

    /** The old bytes are in the condition, so the row still holds what the service opened. */
    private static final String LOCK_AGAIN =
            """
            UPDATE vault.frozen_filing SET locked_content = ?
             WHERE vault_id = ? AND id = ? AND locked_content = ?
            """;

    private static final String DELETE =
            "DELETE FROM vault.frozen_filing WHERE vault_id = ? AND id = ?";

    public void add(
            Tx tx, VaultRef vault, FrozenFilingId id, FilingId filing, byte[] lockedContent) {
        tx.update(
                ADD,
                statement -> {
                    statement.setObject(1, id.value());
                    statement.setObject(2, vault.id().value());
                    statement.setObject(3, filing.value());
                    statement.setBytes(4, lockedContent);
                });
    }

    public Optional<LockedFrozenFiling> one(Tx tx, VaultRef vault, FrozenFilingId id) {
        return tx.one(
                ONE,
                statement -> {
                    statement.setObject(1, vault.id().value());
                    statement.setObject(2, id.value());
                },
                FrozenFilingDao::read);
    }

    /** All copies of this return, the newest first. */
    public List<LockedFrozenFiling> ofFiling(Tx tx, VaultRef vault, FilingId filing) {
        return tx.list(
                OF_FILING,
                statement -> {
                    statement.setObject(1, vault.id().value());
                    statement.setObject(2, filing.value());
                },
                FrozenFilingDao::read);
    }

    /**
     * Writes the same content under a new data key. This is the only change of a row. The service
     * writes the new key in the same transaction.
     *
     * @return false when the vault has no such copy, or when its bytes are not the opened ones
     */
    public boolean lockAgain(Tx tx, VaultRef vault, RelockedCopy copy) {
        return tx.update(
                        LOCK_AGAIN,
                        statement -> {
                            statement.setBytes(1, copy.after());
                            statement.setObject(2, vault.id().value());
                            statement.setObject(3, copy.id().value());
                            statement.setBytes(4, copy.before());
                        })
                == 1;
    }

    /** Deletes this copy only, without its data key. False when the vault has no such copy. */
    public boolean delete(Tx tx, VaultRef vault, FrozenFilingId id) {
        return tx.update(
                        DELETE,
                        statement -> {
                            statement.setObject(1, vault.id().value());
                            statement.setObject(2, id.value());
                        })
                == 1;
    }

    /** Nobody can open a copy without its key again, so this is a fault and no empty answer. */
    private static LockedFrozenFiling read(ResultSet row) throws SQLException {
        byte[] lockedKey = row.getBytes("locked_key");
        if (lockedKey == null) {
            throw new IllegalStateException("a frozen copy has no data key");
        }
        return new LockedFrozenFiling(
                new FilingId(row.getObject("filing_id", UUID.class)),
                row.getObject("created_at", OffsetDateTime.class).toInstant(),
                new LockedRecord(
                        row.getObject("id", UUID.class),
                        row.getInt("version"),
                        row.getBytes("locked_content"),
                        lockedKey,
                        row.getInt("epoch")));
    }
}
