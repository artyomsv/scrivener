package docvault.service.period.dao;

import docvault.service.db.ChangeKind;
import docvault.service.db.Tx;
import docvault.service.period.FilingId;
import docvault.service.period.LockedFiling;
import docvault.service.period.PeriodId;
import docvault.service.vault.LockedRecord;
import docvault.service.vault.dao.VaultRef;
import jakarta.inject.Singleton;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * The table vault.filing (docs/spec/02, sections 5 and 6.13). It moves closed bytes and opens
 * nothing. The service writes and deletes the data key of a version in the same transaction. A
 * return goes only with its period.
 */
@Singleton
public class FilingDao {

    /** A second request waits for the first one and then adds nothing. */
    private static final String ADD =
            """
            INSERT INTO vault.filing (id, vault_id, period_id, locked_content) VALUES (?, ?, ?, ?)
            ON CONFLICT (vault_id, period_id) DO NOTHING
            """;

    private static final String SELECT =
            """
            SELECT f.id, f.period_id, f.version, f.locked_content, k.locked_key, k.epoch
              FROM vault.filing f
              LEFT JOIN vault.data_key k
                ON k.vault_id = f.vault_id AND k.record_type = 'filing' AND k.record_id = f.id
               AND k.part = 'content' AND k.version = f.version
             WHERE f.vault_id = ?
            """;

    private static final String ONE = SELECT + " AND f.id = ?";

    private static final String OF_PERIOD = SELECT + " AND f.period_id = ?";

    private static final String IDS = "SELECT id, period_id FROM vault.filing WHERE vault_id = ?";

    private static final String UPDATE =
            """
            UPDATE vault.filing
               SET version = version + 1, locked_content = ?, updated_at = now()
             WHERE vault_id = ? AND id = ? AND version = ?
            """;

    /**
     * Adds a return with the version 1.
     *
     * @return false when the period has a return already
     */
    public boolean add(Tx tx, VaultRef vault, FilingId id, PeriodId period, byte[] lockedContent) {
        int added =
                tx.update(
                        ADD,
                        statement -> {
                            statement.setObject(1, id.value());
                            statement.setObject(2, vault.id().value());
                            statement.setObject(3, period.value());
                            statement.setBytes(4, lockedContent);
                        });
        if (added == 1) {
            tx.changed(ChangeKind.FILING, id.value(), 1);
        }
        return added == 1;
    }

    public Optional<LockedFiling> one(Tx tx, VaultRef vault, FilingId id) {
        return find(tx, ONE, vault, id.value());
    }

    /** The return of this period. A period has one at most. */
    public Optional<LockedFiling> ofPeriod(Tx tx, VaultRef vault, PeriodId period) {
        return find(tx, OF_PERIOD, vault, period.value());
    }

    /** The return of each period that has one. This opens nothing. */
    public Map<PeriodId, FilingId> idsByPeriod(Tx tx, VaultRef vault) {
        return tx
                .list(
                        IDS,
                        statement -> statement.setObject(1, vault.id().value()),
                        row ->
                                Map.entry(
                                        new PeriodId(row.getObject("period_id", UUID.class)),
                                        new FilingId(row.getObject("id", UUID.class))))
                .stream()
                .collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    /**
     * Writes the next version.
     *
     * @param version the one that the user saw
     * @return false when the vault has no such return, or when it has another version now
     */
    public boolean update(Tx tx, VaultRef vault, FilingId id, int version, byte[] lockedContent) {
        int written =
                tx.update(
                        UPDATE,
                        statement -> {
                            statement.setBytes(1, lockedContent);
                            statement.setObject(2, vault.id().value());
                            statement.setObject(3, id.value());
                            statement.setInt(4, version);
                        });
        if (written == 1) {
            tx.changed(ChangeKind.FILING, id.value(), version + 1);
        }
        return written == 1;
    }

    private static Optional<LockedFiling> find(Tx tx, String sql, VaultRef vault, UUID id) {
        return tx.one(
                sql,
                statement -> {
                    statement.setObject(1, vault.id().value());
                    statement.setObject(2, id);
                },
                FilingDao::read);
    }

    /** Nobody can open a return without its key again, so this is a fault and no empty answer. */
    private static LockedFiling read(ResultSet row) throws SQLException {
        byte[] lockedKey = row.getBytes("locked_key");
        if (lockedKey == null) {
            throw new IllegalStateException("a return has no data key");
        }
        return new LockedFiling(
                new PeriodId(row.getObject("period_id", UUID.class)),
                new LockedRecord(
                        row.getObject("id", UUID.class),
                        row.getInt("version"),
                        row.getBytes("locked_content"),
                        lockedKey,
                        row.getInt("epoch")));
    }
}
