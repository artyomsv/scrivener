package docvault.service.export;

import docvault.service.account.TestUsers;
import docvault.service.db.Binder;
import java.util.List;

/** What an export writes into the tables of this user. */
final class ExportRows {

    /** The session is the newest one of this user. */
    private static final String LINES =
            """
            SELECT concat_ws(' ', l.action, l.reason, coalesce(l.record_id::text, 'no-record'),
                             l.session_id = (SELECT s.id FROM session.vault_session s
                                              ORDER BY s.created_at DESC LIMIT 1))
              FROM audit.access_log l
             WHERE l.action = 'EXPORT_STARTED'
               AND l.log_user_id = (SELECT log_user_id FROM vault.app_user
                                     WHERE sub = current_setting('docvault.sub'))
            """;

    static final String ONE_LINE = "EXPORT_STARTED no-record t";

    private static final String CHECKS =
            "SELECT purpose || ' ' || state FROM session.unlock_check"
                    + " WHERE purpose <> 'UNLOCK' ORDER BY purpose, state";

    private ExportRows() {}

    /** The lines of the access log for a started export. */
    static List<String> lines(TestUsers users, String sub) {
        return texts(users, sub, LINES);
    }

    /** The purpose and the state of each check for an action of the open vault. */
    static List<String> checks(TestUsers users, String sub) {
        return texts(users, sub, CHECKS);
    }

    private static List<String> texts(TestUsers users, String sub, String query) {
        return users.asUser(sub, tx -> tx.list(query, Binder.NONE, row -> row.getString(1)));
    }
}
