package docvault.service.account;

import docvault.service.account.dao.UserDao;
import docvault.service.account.dao.UserRow;
import docvault.service.db.Sql;
import docvault.service.db.Tx;
import docvault.service.vault.Vaults;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.UUID;

/** The user row of the person who is logged in. */
@Singleton
class Users {

    /** What the database says about the person. */
    record Stored(String language, AppState appState) {}

    private final Sql sql;
    private final UserDao users;
    private final Vaults vaults;

    @Inject
    Users(Sql sql, UserDao users, Vaults vaults) {
        this.sql = sql;
        this.users = users;
        this.vaults = vaults;
    }

    /** The first call after the first login makes the row (docs/spec/03, section 2). */
    Stored readOrCreate() {
        return sql.asUser(tx -> {
            UserRow user = users.mine(tx).orElseGet(() -> create(tx));
            return new Stored(user.language(), AppState.of(user.state(), vaults.myState(tx)));
        });
    }

    /** True after the first call of GET /api/me. */
    boolean isKnown(Tx tx) {
        return users.mine(tx).isPresent();
    }

    /** What the database says now, also when the request passed the first check before. */
    boolean isClosing(Tx tx) {
        return users.mine(tx).filter(user -> user.state() == UserState.CLOSING).isPresent();
    }

    /** Without a row it is a new account, which has no vault. */
    AppState state() {
        return sql.asUser(tx -> {
            UserState user = users.mine(tx).map(UserRow::state).orElse(UserState.ACTIVE);
            return AppState.of(user, vaults.myState(tx));
        });
    }

    private UserRow create(Tx tx) {
        users.create(tx, new LogUserId(UUID.randomUUID()));
        return users.mine(tx).orElseThrow();
    }
}
