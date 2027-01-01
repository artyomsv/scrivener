package docvault.service.account;

import docvault.service.account.dao.UserDao;
import docvault.service.account.dao.UserRow;
import docvault.service.db.Sql;
import docvault.service.db.Tx;
import docvault.service.deletion.AccountTasks;
import docvault.service.vault.Vaults;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.Optional;
import java.util.UUID;

/** The user row of the person who is logged in. */
@Singleton
class Users {

    /** What the database says about the person. */
    record Stored(String language, AppState appState) {}

    private final Sql sql;
    private final UserDao users;
    private final Vaults vaults;
    private final AccountTasks tasks;

    @Inject
    Users(Sql sql, UserDao users, Vaults vaults, AccountTasks tasks) {
        this.sql = sql;
        this.users = users;
        this.vaults = vaults;
        this.tasks = tasks;
    }

    /**
     * The first call after the first login makes the row (docs/spec/03, section 2). Empty for an
     * old login of a deleted account, which gets no new row.
     */
    Optional<Stored> readOrCreate() {
        return sql.asUser(tx -> {
            Optional<UserRow> known = users.mine(tx);
            if (isDeleted(tx, known)) {
                return Optional.empty();
            }
            UserRow user = known.orElseGet(() -> create(tx));
            return Optional.of(
                    new Stored(user.language(), AppState.of(user.state(), vaults.myState(tx))));
        });
    }

    /**
     * The task of a deletion stays longer than the row of the user, until no token of the old login
     * is good any more (docs/spec/03, section 2).
     */
    private boolean isDeleted(Tx tx, Optional<UserRow> user) {
        return user.isEmpty() && tasks.open(tx).isPresent();
    }

    /** True after the first call of GET /api/me. */
    boolean isKnown(Tx tx) {
        return users.mine(tx).isPresent();
    }

    /** What the database says now, also when the request passed the first check before. */
    boolean isClosing(Tx tx) {
        return users.mine(tx).filter(user -> user.state() == UserState.CLOSING).isPresent();
    }

    /**
     * Without a row it is a new account, which has no vault. An old login of a deleted account is
     * no login.
     */
    AppState state() {
        return sql.asUser(tx -> {
            Optional<UserRow> known = users.mine(tx);
            if (isDeleted(tx, known)) {
                throw new Refusal(ErrorCode.LOGIN_REQUIRED);
            }
            UserState user = known.map(UserRow::state).orElse(UserState.ACTIVE);
            return AppState.of(user, vaults.myState(tx));
        });
    }

    private UserRow create(Tx tx) {
        users.create(tx, new LogUserId(UUID.randomUUID()));
        return users.mine(tx).orElseThrow();
    }
}
