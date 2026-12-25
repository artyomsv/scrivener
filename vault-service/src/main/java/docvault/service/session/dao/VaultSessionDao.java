package docvault.service.session.dao;

import docvault.service.db.Tx;
import docvault.service.session.NewSession;
import docvault.service.session.SessionEnds;
import docvault.service.session.StoredSession;
import docvault.service.session.VaultSessionId;
import docvault.service.vault.VaultId;
import docvault.service.vault.dao.VaultRef;
import jakarta.inject.Singleton;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

/**
 * The table session.vault_session for the user of the transaction (docs/spec/01, section 10). The
 * clock of the database decides whether a session has ended. An ended row counts as no row.
 */
@Singleton
public class VaultSessionDao {

    private static final String ADD =
            """
            INSERT INTO session.vault_session
              (lookup_id, id, sub, sid, vault_id, epoch, device_type, locked_vault_key,
               idle_ends_at, total_ends_at)
            VALUES (?, ?, current_setting('docvault.sub'), ?, ?, ?, ?, ?,
                    least(now() + make_interval(secs => ?), ?), ?)
            """;

    private static final String VALID =
            """
            SELECT id, vault_id, epoch, idle_ends_at, total_ends_at FROM session.vault_session
             WHERE lookup_id = ? AND sub = current_setting('docvault.sub') AND sid = ?
               AND now() < least(idle_ends_at, total_ends_at)
            """;

    /** Rounded up, so after this time the last session has really ended. */
    private static final String TIME_LEFT =
            """
            SELECT ceil(extract(epoch FROM max(idle_ends_at) - now()) * 1000)::bigint
              FROM session.vault_session
             WHERE vault_id = ? AND epoch = ? AND sub = current_setting('docvault.sub')
               AND now() < least(idle_ends_at, total_ends_at)
            HAVING count(*) > 0
            """;

    /** Skips a gain of up to 15 seconds, to save writes. */
    private static final String KEEP_OPEN =
            """
            UPDATE session.vault_session
               SET last_active_at = now(),
                   idle_ends_at = least(now() + make_interval(secs => ?), total_ends_at)
             WHERE lookup_id = ? AND sub = current_setting('docvault.sub') AND sid = ?
               AND now() < least(idle_ends_at, total_ends_at)
               AND least(now() + make_interval(secs => ?), total_ends_at)
                   > idle_ends_at + interval '15 seconds'
            RETURNING idle_ends_at, total_ends_at
            """;

    /** The database refuses a session with a vault key of an old epoch. */
    public void add(Tx tx, VaultRef vault, NewSession session, Duration idle) {
        OffsetDateTime totalEnd = session.totalEndsAt().atOffset(ZoneOffset.UTC);
        tx.update(
                ADD,
                statement -> {
                    statement.setBytes(1, session.lookupId());
                    statement.setObject(2, session.id().value());
                    statement.setString(3, session.sid());
                    statement.setObject(4, vault.id().value());
                    statement.setInt(5, vault.epoch());
                    statement.setString(6, session.device().name());
                    statement.setBytes(7, session.lockedVaultKey());
                    statement.setDouble(8, (double) idle.toSeconds());
                    statement.setObject(9, totalEnd);
                    statement.setObject(10, totalEnd);
                });
    }

    /** The session of this cookie and this login. Empty when it has ended. */
    public Optional<StoredSession> valid(Tx tx, byte[] lookupId, String sid) {
        return tx.one(
                VALID,
                statement -> {
                    statement.setBytes(1, lookupId);
                    statement.setString(2, sid);
                },
                VaultSessionDao::read);
    }

    /** The time until the last session of this vault ends. Empty when all have ended. */
    public Optional<Duration> timeLeft(Tx tx, VaultRef vault) {
        return tx.one(
                TIME_LEFT,
                statement -> {
                    statement.setObject(1, vault.id().value());
                    statement.setInt(2, vault.epoch());
                },
                row -> Duration.ofMillis(row.getLong(1)));
    }

    /**
     * Moves the idle end after an action of the user, never behind the total end.
     *
     * @return the new times. Empty when nothing changed: the gain is small, or the session has
     *     ended
     */
    public Optional<SessionEnds> keepOpen(Tx tx, byte[] lookupId, String sid, Duration idle) {
        return tx.one(
                KEEP_OPEN,
                statement -> {
                    statement.setDouble(1, (double) idle.toSeconds());
                    statement.setBytes(2, lookupId);
                    statement.setString(3, sid);
                    statement.setDouble(4, (double) idle.toSeconds());
                },
                VaultSessionDao::readEnds);
    }

    private static StoredSession read(ResultSet row) throws SQLException {
        return new StoredSession(
                new VaultSessionId(row.getObject("id", UUID.class)),
                new VaultId(row.getObject("vault_id", UUID.class)),
                row.getInt("epoch"),
                readEnds(row));
    }

    private static SessionEnds readEnds(ResultSet row) throws SQLException {
        return new SessionEnds(
                row.getObject("idle_ends_at", OffsetDateTime.class).toInstant(),
                row.getObject("total_ends_at", OffsetDateTime.class).toInstant());
    }
}
