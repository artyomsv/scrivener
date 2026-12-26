package docvault.service.vault.dao;

import docvault.service.db.Binder;
import docvault.service.db.Tx;
import docvault.service.vault.CheckId;
import docvault.service.vault.CheckPurpose;
import docvault.service.vault.CheckState;
import docvault.service.vault.MethodId;
import docvault.service.vault.StoredCheck;
import jakarta.inject.Singleton;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * The table session.unlock_check (docs/spec/01, sections 8 and 14). The user is always the one of
 * the transaction, and each time is of the clock of the database. Each change of a state names the
 * state before it, so of two requests at the same time only one gets "true".
 */
@Singleton
public class UnlockCheckDao {

    private static final String ADD =
            """
            INSERT INTO session.unlock_check
              (id, sub, sid, vault_id, purpose, method_id, expires_at)
            VALUES (?, current_setting('docvault.sub'), ?, ?, ?, ?,
                    now() + make_interval(secs => ?))
            """;

    private static final String END_STARTED =
            """
            UPDATE session.unlock_check SET state = 'EXPIRED', ended_at = now()
             WHERE sub = current_setting('docvault.sub') AND sid = ? AND purpose = ?
               AND state = 'STARTED'
            """;

    private static final String NOW = "SELECT now() AS now";

    private static final String MINE =
            """
            SELECT purpose, method_id, state, expires_at FROM session.unlock_check
             WHERE id = ? AND sub = current_setting('docvault.sub') AND sid = ?
            """;

    private static final String PASS =
            """
            UPDATE session.unlock_check
               SET state = 'PASSED', expires_at = now() + make_interval(secs => ?)
             WHERE id = ? AND sub = current_setting('docvault.sub') AND sid = ?
               AND state = 'STARTED' AND now() < expires_at
            """;

    /** Also after the end time: the key came before it, and it was wrong. */
    private static final String FAIL =
            """
            UPDATE session.unlock_check SET state = 'FAILED', ended_at = now()
             WHERE id = ? AND sub = current_setting('docvault.sub') AND sid = ?
               AND state = 'STARTED'
            """;

    private static final String USE =
            """
            UPDATE session.unlock_check SET state = 'USED', ended_at = now()
             WHERE id = ? AND sub = current_setting('docvault.sub') AND sid = ?
               AND purpose = ? AND state = 'PASSED' AND now() < expires_at
            """;

    private static final String FAILED_AT =
            """
            SELECT ended_at FROM session.unlock_check
             WHERE sub = current_setting('docvault.sub') AND state = 'FAILED'
               AND ended_at > now() - make_interval(secs => ?)
             ORDER BY ended_at
            """;

    /** Adds a STARTED check for the login "sid". It ends after "life" (L05). */
    public void add(
            Tx tx,
            VaultRef vault,
            CheckId id,
            String sid,
            CheckPurpose purpose,
            MethodId method,
            Duration life) {
        tx.update(
                ADD,
                statement -> {
                    statement.setObject(1, id.value());
                    statement.setString(2, sid);
                    statement.setObject(3, vault.id().value());
                    statement.setString(4, purpose.name());
                    statement.setObject(5, method.value());
                    statement.setDouble(6, (double) life.toSeconds());
                });
    }

    /**
     * STARTED to EXPIRED for each check with this purpose in this login. A passed one stays,
     * because its action can still come.
     */
    public int endStarted(Tx tx, String sid, CheckPurpose purpose) {
        return tx.update(
                END_STARTED,
                statement -> {
                    statement.setString(1, sid);
                    statement.setString(2, purpose.name());
                });
    }

    /** The start of this transaction, as all times of this table. */
    public Instant now(Tx tx) {
        return tx.one(
                        NOW,
                        Binder.NONE,
                        row -> row.getObject("now", OffsetDateTime.class).toInstant())
                .orElseThrow();
    }

    /** Empty also for a check of another user or of another login. */
    public Optional<StoredCheck> mine(Tx tx, CheckId id, String sid) {
        return tx.one(MINE, check(id, sid), UnlockCheckDao::read);
    }

    /** STARTED to PASSED. The user gets a new time for the action. */
    public boolean pass(Tx tx, CheckId id, String sid, Duration life) {
        return tx.update(
                        PASS,
                        statement -> {
                            statement.setDouble(1, (double) life.toSeconds());
                            statement.setObject(2, id.value());
                            statement.setString(3, sid);
                        })
                == 1;
    }

    /** STARTED to FAILED. The row counts for L08. */
    public boolean fail(Tx tx, CheckId id, String sid) {
        return tx.update(FAIL, check(id, sid)) == 1;
    }

    /** PASSED to USED, in the transaction of the action. False gives no reason. */
    public boolean use(Tx tx, CheckId id, String sid, CheckPurpose purpose) {
        return tx.update(
                        USE,
                        statement -> {
                            statement.setObject(1, id.value());
                            statement.setString(2, sid);
                            statement.setString(3, purpose.name());
                        })
                == 1;
    }

    /** When the checks of this user failed, in all logins, not longer ago than "window". */
    public List<Instant> failedAt(Tx tx, Duration window) {
        return tx.list(
                FAILED_AT,
                statement -> statement.setDouble(1, (double) window.toSeconds()),
                row -> row.getObject("ended_at", OffsetDateTime.class).toInstant());
    }

    private static Binder check(CheckId id, String sid) {
        return statement -> {
            statement.setObject(1, id.value());
            statement.setString(2, sid);
        };
    }

    private static StoredCheck read(ResultSet row) throws SQLException {
        return new StoredCheck(
                CheckPurpose.valueOf(row.getString("purpose")),
                new MethodId(row.getObject("method_id", UUID.class)),
                CheckState.valueOf(row.getString("state")),
                row.getObject("expires_at", OffsetDateTime.class).toInstant());
    }
}
