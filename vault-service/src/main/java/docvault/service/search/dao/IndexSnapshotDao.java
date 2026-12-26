package docvault.service.search.dao;

import docvault.service.db.Tx;
import docvault.service.search.LockedSnapshot;
import docvault.service.vault.LockedRecord;
import docvault.service.vault.dao.VaultRef;
import jakarta.inject.Singleton;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Optional;
import java.util.UUID;

/**
 * The table vault.index_snapshot (docs/spec/02, sections 5 and 6.11). A vault has one row at most,
 * and the ID of the record is the ID of the vault. The class moves closed bytes and opens nothing.
 * The service writes and deletes the data key of a version in the same transaction.
 */
@Singleton
public class IndexSnapshotDao {

    /** A second save waits for the first one and then adds nothing. */
    private static final String ADD =
            """
            INSERT INTO vault.index_snapshot (vault_id, padded_bytes, locked_content)
            VALUES (?, ?, ?)
            ON CONFLICT (vault_id) DO NOTHING
            """;

    private static final String ONE =
            """
            SELECT s.vault_id, s.version, s.padded_bytes, s.locked_content, k.locked_key, k.epoch
              FROM vault.index_snapshot s
              LEFT JOIN vault.data_key k
                ON k.vault_id = s.vault_id AND k.record_type = 'index_snapshot'
               AND k.record_id = s.vault_id AND k.part = 'content' AND k.version = s.version
             WHERE s.vault_id = ?
            """;

    private static final String UPDATE =
            """
            UPDATE vault.index_snapshot
               SET version = version + 1, padded_bytes = ?, locked_content = ?, saved_at = now()
             WHERE vault_id = ? AND version = ?
            """;

    private static final String DELETE = "DELETE FROM vault.index_snapshot WHERE vault_id = ?";

    /**
     * Adds the first snapshot with the version 1.
     *
     * @param paddedBytes the size of all index files in S3
     * @return false when the vault has a snapshot already
     */
    public boolean add(Tx tx, VaultRef vault, long paddedBytes, byte[] lockedContent) {
        return tx.update(
                        ADD,
                        statement -> {
                            statement.setObject(1, vault.id().value());
                            statement.setLong(2, paddedBytes);
                            statement.setBytes(3, lockedContent);
                        })
                == 1;
    }

    /** Empty when the index of this vault was never saved. */
    public Optional<LockedSnapshot> one(Tx tx, VaultRef vault) {
        return tx.one(
                ONE,
                statement -> statement.setObject(1, vault.id().value()),
                IndexSnapshotDao::read);
    }

    /**
     * Writes the next version.
     *
     * @param version the one that this save started from
     * @return false when the vault has no snapshot, or when it has another version now
     */
    public boolean update(
            Tx tx, VaultRef vault, int version, long paddedBytes, byte[] lockedContent) {
        return tx.update(
                        UPDATE,
                        statement -> {
                            statement.setLong(1, paddedBytes);
                            statement.setBytes(2, lockedContent);
                            statement.setObject(3, vault.id().value());
                            statement.setInt(4, version);
                        })
                == 1;
    }

    /** Before a new build of the index. The data key and the files in S3 stay. */
    public boolean delete(Tx tx, VaultRef vault) {
        return tx.update(DELETE, statement -> statement.setObject(1, vault.id().value())) == 1;
    }

    /** Nobody can open a snapshot without its key again, so this is a fault and no empty answer. */
    private static LockedSnapshot read(ResultSet row) throws SQLException {
        byte[] lockedKey = row.getBytes("locked_key");
        if (lockedKey == null) {
            throw new IllegalStateException("an index snapshot has no data key");
        }
        return new LockedSnapshot(
                row.getLong("padded_bytes"),
                new LockedRecord(
                        row.getObject("vault_id", UUID.class),
                        row.getInt("version"),
                        row.getBytes("locked_content"),
                        lockedKey,
                        row.getInt("epoch")));
    }
}
