package docvault.service.web.dao;

import docvault.service.db.Binder;
import docvault.service.db.Tx;
import docvault.service.web.RequestKey;
import jakarta.inject.Singleton;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;

/**
 * The table vault.idempotency_key (docs/spec/02, section 5). The user is always the one of the
 * transaction. No method changes a row.
 */
@Singleton
public class IdempotencyDao {

    /**
     * A second request with the same key waits here for the end of the first transaction. Then it
     * adds nothing, or it adds its own row when the first one failed.
     */
    private static final String ADD =
            """
            INSERT INTO vault.idempotency_key
              (sub, key_hash, route, body_check, record_id, expires_at)
            VALUES (current_setting('docvault.sub'), ?, ?, ?, ?, now() + make_interval(secs => ?))
            ON CONFLICT (sub, key_hash) DO NOTHING
            """;

    private static final String MINE =
            """
            SELECT route, body_check, record_id FROM vault.idempotency_key
             WHERE sub = current_setting('docvault.sub') AND key_hash = ?
            """;

    private static final String DELETE_MINE =
            "DELETE FROM vault.idempotency_key WHERE sub = current_setting('docvault.sub')";

    /** The worker role sees only these three columns. */
    private static final String DELETE_EXPIRED =
            """
            DELETE FROM vault.idempotency_key
             WHERE (sub, key_hash) IN (SELECT sub, key_hash FROM vault.idempotency_key
                                        WHERE expires_at < now() ORDER BY expires_at LIMIT ?)
            """;

    /** False when this user has used the key before. */
    public boolean add(Tx tx, RequestKey key, UUID recordId, Duration kept) {
        return tx.update(
                        ADD,
                        statement -> {
                            statement.setBytes(1, key.keyHash());
                            statement.setString(2, key.route());
                            statement.setBytes(3, key.bodyCheck());
                            statement.setObject(4, recordId);
                            statement.setDouble(5, (double) kept.toSeconds());
                        })
                == 1;
    }

    /** The row of the user of this transaction. */
    public Optional<StoredKey> mine(Tx tx, byte[] keyHash) {
        return tx.one(
                MINE,
                statement -> statement.setBytes(1, keyHash),
                row ->
                        new StoredKey(
                                row.getString("route"),
                                row.getBytes("body_check"),
                                row.getObject("record_id", UUID.class)));
    }

    /** Deletes all rows of the user of this transaction. */
    public void deleteMine(Tx tx) {
        tx.update(DELETE_MINE, Binder.NONE);
    }

    /** Deletes the oldest rows after their end time, for all users. Only the worker role may. */
    public int deleteExpired(Tx tx, int most) {
        return tx.update(DELETE_EXPIRED, statement -> statement.setInt(1, most));
    }
}
