package docvault.service.account.dao;

import docvault.service.account.LogUserId;
import docvault.service.account.UserState;
import docvault.service.db.Binder;
import docvault.service.db.ChangeKind;
import docvault.service.db.Tx;
import docvault.service.vault.VaultId;
import docvault.service.web.Language;
import jakarta.inject.Singleton;
import java.sql.Types;
import java.util.Locale;
import java.util.Optional;

/** The table vault.app_user (docs/spec/02, section 5). */
@Singleton
public class UserDao {

    private static final String MINE =
            """
            SELECT language, month_limit_micros, state FROM vault.app_user
             WHERE sub = current_setting('docvault.sub')
            """;

    /** Two first requests can come at the same time. The second one waits, then adds nothing. */
    private static final String CREATE =
            """
            INSERT INTO vault.app_user (sub, log_user_id)
            VALUES (current_setting('docvault.sub'), ?)
            ON CONFLICT (sub) DO NOTHING
            """;

    /** Also stops a new row that names this one, for example a new vault. */
    private static final String HOLD =
            """
            SELECT state FROM vault.app_user
             WHERE sub = current_setting('docvault.sub') FOR UPDATE
            """;

    private static final String DELETE =
            "DELETE FROM vault.app_user WHERE sub = current_setting('docvault.sub')";

    private static final String SET_STATE =
            """
            UPDATE vault.app_user SET state = ?, updated_at = now()
             WHERE sub = current_setting('docvault.sub')
            """;

    private static final String SET_LANGUAGE =
            """
            UPDATE vault.app_user SET language = ?, updated_at = now()
             WHERE sub = current_setting('docvault.sub')
            """;

    private static final String SET_MONTH_LIMIT =
            """
            UPDATE vault.app_user SET month_limit_micros = ?, updated_at = now()
             WHERE sub = current_setting('docvault.sub')
            """;

    /** The row of the user of this transaction. */
    public Optional<UserRow> mine(Tx tx) {
        return tx.one(
                MINE,
                Binder.NONE,
                row ->
                        new UserRow(
                                row.getString("language"),
                                Optional.ofNullable(
                                        row.getObject("month_limit_micros", Long.class)),
                                UserState.valueOf(row.getString("state"))));
    }

    /** Makes the row of the user of this transaction, if there is none. */
    public void create(Tx tx, LogUserId logUserId) {
        tx.update(CREATE, statement -> statement.setObject(1, logUserId.value()));
    }

    /** Locks the row of the user until the transaction ends. Empty when there is none. */
    public Optional<UserState> hold(Tx tx) {
        return tx.one(HOLD, Binder.NONE, row -> UserState.valueOf(row.getString("state")));
    }

    /** Deletes the row of the user. A vault of this user would stop it. */
    public void delete(Tx tx) {
        tx.update(DELETE, Binder.NONE);
    }

    /**
     * The caller holds the row.
     *
     * @param vault the change feed names the account by its vault. Without one it says nothing
     */
    public void setState(Tx tx, UserState state, Optional<VaultId> vault) {
        tx.update(SET_STATE, statement -> statement.setString(1, state.name()));
        vault.ifPresent(id -> tx.changed(ChangeKind.ACCOUNT, id.value()));
    }

    /**
     * Changes nothing when the user has no row.
     *
     * @param vault the change feed names the account by its vault. Without one it says nothing
     */
    public void setLanguage(Tx tx, Language language, Optional<VaultId> vault) {
        String code = language.name().toLowerCase(Locale.ROOT);
        tx.update(SET_LANGUAGE, statement -> statement.setString(1, code));
        vault.ifPresent(id -> tx.changed(ChangeKind.ACCOUNT, id.value()));
    }

    /** The same for the limit of the AI cost. Empty for the default. */
    public void setMonthLimit(Tx tx, Optional<Long> micros, Optional<VaultId> vault) {
        tx.update(
                SET_MONTH_LIMIT,
                statement -> statement.setObject(1, micros.orElse(null), Types.BIGINT));
        vault.ifPresent(id -> tx.changed(ChangeKind.ACCOUNT, id.value()));
    }
}
