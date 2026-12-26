package docvault.service.session;

import docvault.service.db.Binder;
import docvault.service.vault.dao.TestVaults;
import java.util.List;

/** The access log of a user. */
final class SessionLog {

    private SessionLog() {}

    /** Each line as "action reason session", the oldest one first. */
    static List<String> of(TestVaults users, String user) {
        return users.asUser(
                user,
                tx ->
                        tx.list(
                                """
                                SELECT concat_ws(' ', action, coalesce(reason, '-'), session_id)
                                  FROM audit.access_log
                                 WHERE log_user_id = (SELECT log_user_id FROM vault.app_user
                                                       WHERE sub = current_setting('docvault.sub'))
                                 ORDER BY id
                                """,
                                Binder.NONE,
                                row -> row.getString(1)));
    }
}
