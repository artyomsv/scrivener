package docvault.service.accesslog.dao;

import docvault.service.accesslog.AccessAction;
import docvault.service.accesslog.AccessEvent;
import docvault.service.accesslog.AccessLogEntry;
import docvault.service.accesslog.LockReason;
import docvault.service.db.Binder;
import docvault.service.db.Tx;
import docvault.service.web.Page;
import docvault.service.web.PageParams;
import jakarta.inject.Singleton;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * The table audit.access_log (docs/spec/02, section 5). It only grows, so there is no method to
 * change or delete a line. The user is always the one of the transaction, never an argument.
 */
@Singleton
public class AccessLogDao {

    private static final String ADD =
            """
            INSERT INTO audit.access_log (log_user_id, action, reason, record_id, session_id)
            SELECT log_user_id, ?, ?, ?, ? FROM vault.app_user
             WHERE sub = current_setting('docvault.sub')
            """;

    private static final String HAS =
            """
            SELECT EXISTS (
              SELECT 1 FROM audit.access_log
               WHERE log_user_id = (SELECT log_user_id FROM vault.app_user
                                     WHERE sub = current_setting('docvault.sub'))
                 AND action = ? AND record_id = ? AND session_id = ?)
            """;

    private static final String COUNT =
            """
            SELECT count(*) FROM audit.access_log
             WHERE log_user_id = (SELECT log_user_id FROM vault.app_user
                                   WHERE sub = current_setting('docvault.sub'))
            """;

    private static final String PAGE =
            """
            SELECT id, at, action, reason, record_id, session_id FROM audit.access_log
             WHERE log_user_id = (SELECT log_user_id FROM vault.app_user
                                   WHERE sub = current_setting('docvault.sub'))
             ORDER BY id DESC LIMIT ? OFFSET ?
            """;

    private static final String BEFORE =
            """
            SELECT id, at, action, reason, record_id, session_id FROM audit.access_log
             WHERE log_user_id = (SELECT log_user_id FROM vault.app_user
                                   WHERE sub = current_setting('docvault.sub'))
               AND id < ?
             ORDER BY id DESC LIMIT ?
            """;

    /** Adds a line in the transaction of the action, so none of the two is there alone. */
    public void add(Tx tx, AccessEvent event) {
        int added =
                tx.update(
                        ADD,
                        statement -> {
                            statement.setString(1, event.action().name());
                            statement.setString(2, event.reason().map(Enum::name).orElse(null));
                            statement.setObject(3, event.recordId().orElse(null), Types.OTHER);
                            statement.setObject(4, event.sessionId().orElse(null), Types.OTHER);
                        });
        if (added != 1) {
            throw new IllegalStateException("no line in the access log without a user");
        }
    }

    /** True when the user has a line of this action with this record and this session. */
    public boolean has(Tx tx, AccessEvent event) {
        return tx.one(
                        HAS,
                        statement -> {
                            statement.setString(1, event.action().name());
                            statement.setObject(2, event.recordId().orElseThrow());
                            statement.setObject(3, event.sessionId().orElseThrow());
                        },
                        row -> row.getBoolean(1))
                .orElseThrow();
    }

    /** The newest line first. */
    public Page<AccessLogEntry> page(Tx tx, PageParams params) {
        long total = tx.one(COUNT, Binder.NONE, row -> row.getLong(1)).orElseThrow();
        List<AccessLogEntry> entries =
                tx.list(
                        PAGE,
                        statement -> {
                            statement.setInt(1, params.limit());
                            statement.setInt(2, params.offset());
                        },
                        AccessLogDao::read);
        return Page.of(params, entries, total);
    }

    /** The lines below this ID, the newest first. */
    public List<AccessLogEntry> before(Tx tx, long id, int most) {
        return tx.list(
                BEFORE,
                statement -> {
                    statement.setLong(1, id);
                    statement.setInt(2, most);
                },
                AccessLogDao::read);
    }

    private static AccessLogEntry read(ResultSet row) throws SQLException {
        return new AccessLogEntry(
                row.getLong("id"),
                row.getObject("at", OffsetDateTime.class).toInstant(),
                new AccessEvent(
                        AccessAction.valueOf(row.getString("action")),
                        Optional.ofNullable(row.getString("reason")).map(LockReason::valueOf),
                        Optional.ofNullable(row.getObject("record_id", UUID.class)),
                        Optional.ofNullable(row.getObject("session_id", UUID.class))));
    }
}
