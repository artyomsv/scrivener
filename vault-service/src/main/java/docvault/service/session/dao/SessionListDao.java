package docvault.service.session.dao;

import docvault.service.db.Tx;
import docvault.service.session.ChosenSession;
import docvault.service.session.DeviceType;
import docvault.service.session.ListedSession;
import docvault.service.session.VaultSessionId;
import jakarta.inject.Singleton;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * The rows of session.vault_session for the list that the user sees (docs/spec/01, section 10.5).
 * The lookup ID and the "sid" are only compared in the database. No statement gives them back.
 */
@Singleton
public class SessionListDao {

    private static final String LIST =
            """
            SELECT encode(lookup_id, 'hex') AS secret, id, device_type, created_at, last_active_at, idle_ends_at, total_ends_at,
                   (lookup_id = ? AND sid = ?) AS is_of_this_browser
              FROM session.vault_session
             WHERE sub = current_setting('docvault.sub')
               AND now() < least(idle_ends_at, total_ends_at)
             ORDER BY created_at DESC, id
            """;

    /** An ended row can wait for the sweep, and then its own end is the reason. */
    private static final String DELETE =
            """
            DELETE FROM session.vault_session
             WHERE id = ?
            RETURNING id, vault_id, lookup_id = ? AS is_of_this_browser,
                      CASE WHEN total_ends_at <= now() THEN 'TOTAL'
                           WHEN idle_ends_at <= now() THEN 'IDLE'
                           ELSE 'USER_ENDED_SESSION' END AS reason
            """;

    /**
     * All sessions of the user that have not ended, the newest one first.
     *
     * @param lookupId of the cookie of this browser. Empty without a cookie
     * @param sid the login of the browser. A cookie of another login is no session of it
     */
    public List<ListedSession> all(Tx tx, byte[] lookupId, String sid) {
        return tx.list(
                LIST,
                statement -> {
                    statement.setBytes(1, lookupId);
                    statement.setString(2, sid);
                },
                SessionListDao::read);
    }

    /**
     * Ends one session of the user.
     *
     * @param lookupId of the cookie of this browser. Empty without a cookie
     * @return empty when the user has no such session
     */
    public Optional<ChosenSession> delete(Tx tx, VaultSessionId id, byte[] lookupId) {
        return tx.one(
                DELETE,
                statement -> {
                    statement.setObject(1, id.value());
                    statement.setBytes(2, lookupId);
                },
                row ->
                        new ChosenSession(
                                VaultSessionDao.readEnded(row),
                                row.getBoolean("is_of_this_browser")));
    }

    private static ListedSession read(ResultSet row) throws SQLException {
        return new ListedSession(
                new VaultSessionId(row.getObject("id", UUID.class)),
                row.getBoolean("is_of_this_browser"),
                DeviceType.valueOf(row.getString("device_type")),
                time(row, "created_at"),
                time(row, "last_active_at"),
                VaultSessionDao.readEnds(row),
                row.getString("secret"));
    }

    private static Instant time(ResultSet row, String column) throws SQLException {
        return row.getObject(column, OffsetDateTime.class).toInstant();
    }
}
