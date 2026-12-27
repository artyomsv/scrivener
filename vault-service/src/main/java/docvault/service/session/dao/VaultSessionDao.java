package docvault.service.session.dao;

import docvault.service.accesslog.LockReason;
import docvault.service.db.Binder;
import docvault.service.db.Tx;
import docvault.service.session.EndedSession;
import docvault.service.session.MismatchedSession;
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
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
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

    /** Whole milliseconds, never rounded up. The same now() as in ADD of this transaction. */
    private static final String TOTAL_END =
            """
            SELECT total_end
              FROM (SELECT date_trunc('milliseconds',
                                      least(now() + make_interval(secs => ?), ?)) AS total_end)
                   AS new_session
             WHERE total_end > now()
            """;

    /** An ended row can wait for the sweep, and then its own end is the reason. */
    private static final String DELETE =
            """
            DELETE FROM session.vault_session
             WHERE lookup_id = ? AND sub = current_setting('docvault.sub')
            RETURNING id, vault_id,
                      CASE WHEN total_ends_at <= now() THEN 'TOTAL'
                           WHEN idle_ends_at <= now() THEN 'IDLE'
                           WHEN sid <> ? THEN 'LOGIN_CHANGED'
                           ELSE ? END AS reason
            """;

    private static final String DELETE_ALL =
            """
            DELETE FROM session.vault_session
             WHERE sub = current_setting('docvault.sub')
            RETURNING id, vault_id,
                      CASE WHEN total_ends_at <= now() THEN 'TOTAL'
                           WHEN idle_ends_at <= now() THEN 'IDLE'
                           ELSE ? END AS reason
            """;

    private static final String DELETE_OF_LOGIN =
            """
            DELETE FROM session.vault_session
             WHERE sub = current_setting('docvault.sub') AND sid = ?
            RETURNING id, vault_id,
                      CASE WHEN total_ends_at <= now() THEN 'TOTAL'
                           WHEN idle_ends_at <= now() THEN 'IDLE'
                           ELSE 'LOGOUT' END AS reason
            """;

    /** The idle end is never after the total end. */
    private static final String DELETE_TIMED_OUT =
            """
            DELETE FROM session.vault_session
             WHERE sub = current_setting('docvault.sub') AND idle_ends_at <= now()
            RETURNING id, vault_id,
                      CASE WHEN total_ends_at <= now() THEN 'TOTAL' ELSE 'IDLE' END AS reason
            """;

    /** An ended row is no alarm. It waits for the sweep. */
    private static final String DELETE_OF_ANOTHER_LOGIN =
            """
            DELETE FROM session.vault_session
             WHERE lookup_id = ? AND sub = current_setting('docvault.sub') AND sid <> ?
               AND now() < least(idle_ends_at, total_ends_at)
            RETURNING id, vault_id
            """;

    private static final String VALID =
            """
            SELECT id, vault_id, epoch, idle_ends_at, total_ends_at,
                   (SELECT v.epoch FROM vault.vault v WHERE v.id = vault_id) AS vault_epoch
              FROM session.vault_session
             WHERE lookup_id = ? AND sub = current_setting('docvault.sub') AND sid = ?
               AND now() < least(idle_ends_at, total_ends_at)
            """;

    private static final String HOLD =
            """
            SELECT id FROM session.vault_session
             WHERE lookup_id = ? AND sub = current_setting('docvault.sub') AND sid = ?
               AND now() < least(idle_ends_at, total_ends_at)
               FOR UPDATE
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

    /**
     * The end of a session that starts in this transaction, whatever the user does.
     *
     * @param loginEnd the session never lasts longer than the login
     * @return empty when the login has ended
     */
    public Optional<Instant> totalEnd(Tx tx, Duration total, Instant loginEnd) {
        return tx.one(
                TOTAL_END,
                statement -> {
                    statement.setDouble(1, (double) total.toSeconds());
                    statement.setObject(2, loginEnd.atOffset(ZoneOffset.UTC));
                },
                row -> row.getObject("total_end", OffsetDateTime.class).toInstant());
    }

    /**
     * Ends the session of this cookie.
     *
     * @param sid the login of the browser now. The session can be of an older login
     * @param reason for a session of this login that is still valid
     */
    public Optional<EndedSession> delete(Tx tx, byte[] lookupId, String sid, LockReason reason) {
        return tx.one(
                DELETE,
                statement -> {
                    statement.setBytes(1, lookupId);
                    statement.setString(2, sid);
                    statement.setString(3, reason.name());
                },
                VaultSessionDao::readEnded);
    }

    /**
     * Ends all sessions of the user.
     *
     * @param reason for each session that is still valid
     */
    public List<EndedSession> deleteAll(Tx tx, LockReason reason) {
        return tx.list(
                DELETE_ALL,
                statement -> statement.setString(1, reason.name()),
                VaultSessionDao::readEnded);
    }

    /** Ends the sessions of this login. Those of another login of the user stay. */
    public List<EndedSession> deleteOfLogin(Tx tx, String sid) {
        return tx.list(
                DELETE_OF_LOGIN,
                statement -> statement.setString(1, sid),
                VaultSessionDao::readEnded);
    }

    /** Deletes the sessions of the user whose time is over. */
    public List<EndedSession> deleteTimedOut(Tx tx) {
        return tx.list(DELETE_TIMED_OUT, Binder.NONE, VaultSessionDao::readEnded);
    }

    /** Ends the session of this cookie when it is of another login of the same user. */
    public Optional<MismatchedSession> deleteOfAnotherLogin(Tx tx, byte[] lookupId, String sid) {
        return tx.one(
                DELETE_OF_ANOTHER_LOGIN,
                statement -> {
                    statement.setBytes(1, lookupId);
                    statement.setString(2, sid);
                },
                VaultSessionDao::readMismatched);
    }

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

    /**
     * The same session, and its row is locked until the end of the transaction. A second request of
     * this session that asks for it waits.
     */
    public Optional<VaultSessionId> hold(Tx tx, byte[] lookupId, String sid) {
        return tx.one(
                HOLD,
                statement -> {
                    statement.setBytes(1, lookupId);
                    statement.setString(2, sid);
                },
                row -> new VaultSessionId(row.getObject("id", UUID.class)));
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

    static EndedSession readEnded(ResultSet row) throws SQLException {
        return new EndedSession(
                new VaultSessionId(row.getObject("id", UUID.class)),
                new VaultId(row.getObject("vault_id", UUID.class)),
                LockReason.valueOf(row.getString("reason")));
    }

    private static StoredSession read(ResultSet row) throws SQLException {
        return new StoredSession(
                new VaultSessionId(row.getObject("id", UUID.class)),
                new VaultId(row.getObject("vault_id", UUID.class)),
                row.getInt("epoch"),
                row.getInt("vault_epoch"),
                readEnds(row));
    }

    static MismatchedSession readMismatched(ResultSet row) throws SQLException {
        return new MismatchedSession(
                new VaultSessionId(row.getObject("id", UUID.class)),
                new VaultId(row.getObject("vault_id", UUID.class)));
    }

    static SessionEnds readEnds(ResultSet row) throws SQLException {
        return new SessionEnds(
                row.getObject("idle_ends_at", OffsetDateTime.class).toInstant(),
                row.getObject("total_ends_at", OffsetDateTime.class).toInstant());
    }
}
