package docvault.service.account.dao;

import docvault.service.account.LogUserId;
import docvault.service.account.UserState;
import docvault.service.db.Binder;
import docvault.service.db.Tx;
import jakarta.inject.Singleton;
import java.util.Optional;

/** The table vault.app_user (docs/spec/02, section 5). */
@Singleton
public class UserDao {

    private static final String MINE =
            """
            SELECT language, state FROM vault.app_user
             WHERE sub = current_setting('docvault.sub')
            """;

    /** Two first requests can come at the same time. The second one waits, then adds nothing. */
    private static final String CREATE =
            """
            INSERT INTO vault.app_user (sub, log_user_id)
            VALUES (current_setting('docvault.sub'), ?)
            ON CONFLICT (sub) DO NOTHING
            """;

    /** The row of the user of this transaction. */
    public Optional<UserRow> mine(Tx tx) {
        return tx.one(
                MINE,
                Binder.NONE,
                row ->
                        new UserRow(
                                row.getString("language"),
                                UserState.valueOf(row.getString("state"))));
    }

    /** Makes the row of the user of this transaction, if there is none. */
    public void create(Tx tx, LogUserId logUserId) {
        tx.update(CREATE, statement -> statement.setObject(1, logUserId.value()));
    }
}
