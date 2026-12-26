package docvault.service.account;

import docvault.service.account.dao.UserDao;
import docvault.service.account.dao.UserRow;
import docvault.service.ai.AiMonthLimit;
import docvault.service.db.Sql;
import docvault.service.db.Tx;
import docvault.service.vault.VaultId;
import docvault.service.vault.Vaults;
import docvault.service.web.ErrorCode;
import docvault.service.web.Language;
import docvault.service.web.Refusal;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.Optional;

/** The settings of the person who is logged in. They have no version: the last change wins. */
@Singleton
class MyAccount {

    private final Sql sql;
    private final UserDao users;
    private final Vaults vaults;
    private final AiMonthLimit monthLimit;
    private volatile AccountView last;

    @Inject
    MyAccount(Sql sql, UserDao users, Vaults vaults, AiMonthLimit monthLimit) {
        this.sql = sql;
        this.users = users;
        this.vaults = vaults;
        this.monthLimit = monthLimit;
    }

    AccountView read() {
        AccountView before = last;
        last = sql.asUser(this::view);
        return before == null ? last : before;
    }

    /** Each setting has its own write, so two changes at the same time keep both of them. */
    AccountView change(AccountChange wanted) {
        return sql.asUser(tx -> {
            Optional<VaultId> vault = vaults.mine(tx).map(ref -> ref.id());
            UserRow old = users.mine(tx).orElseThrow(() -> new Refusal(ErrorCode.LOGIN_REQUIRED));
            Language language =
                    wanted.language() == null ? Language.of(old.language()) : wanted.language();
            users.setLanguage(tx, language, vault);
            Optional<Long> limit =
                    wanted.hasLimit()
                            ? wanted.limitUpTo(monthLimit.micros())
                            : old.monthLimitMicros();
            users.setMonthLimit(tx, limit, vault);
            return view(tx);
        });
    }

    /** Only GET /api/me makes the row. The page starts there again. */
    private AccountView view(Tx tx) {
        UserRow user = users.mine(tx).orElseThrow(() -> new Refusal(ErrorCode.LOGIN_REQUIRED));
        long most = monthLimit.micros();
        // The operator can make the maximum smaller than a stored limit.
        return new AccountView(
                Language.of(user.language()),
                Math.min(user.monthLimitMicros().orElse(most), most),
                most,
                user.state());
    }
}
