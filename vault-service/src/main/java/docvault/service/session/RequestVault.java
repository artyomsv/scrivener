package docvault.service.session;

import docvault.service.account.CurrentUser;
import docvault.service.account.Login;
import docvault.service.db.Sql;
import docvault.service.vault.Vaults;
import docvault.service.vault.dao.VaultRef;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import io.quarkus.vertx.http.runtime.CurrentVertxRequest;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;

/**
 * The open vault of the person who sends this request. A REST method with the state V does its work
 * here, so no feature reads a cookie or names a vault.
 */
@Singleton
public class RequestVault {

    private final CurrentVertxRequest request;
    private final CurrentUser user;
    private final Sql sql;
    private final Vaults mine;
    private final OpenVaults vaults;

    @Inject
    RequestVault(
            CurrentVertxRequest request,
            CurrentUser user,
            Sql sql,
            Vaults mine,
            OpenVaults vaults) {
        this.request = request;
        this.user = user;
        this.sql = sql;
        this.mine = mine;
        this.vaults = vaults;
    }

    /** Does the work in one transaction. The vault can end after the first check of the request. */
    public <T> T with(VaultWork<T> work) {
        Login login = user.login().orElseThrow(() -> new Refusal(ErrorCode.LOGIN_REQUIRED));
        SessionName session =
                SessionName.sentBy(request.getCurrent(), login)
                        .orElseThrow(() -> new Refusal(ErrorCode.VAULT_LOCKED));
        VaultRef vault =
                sql.asUser(mine::mine).orElseThrow(() -> new Refusal(ErrorCode.VAULT_LOCKED));
        return vaults.withVault(vault.id(), session.sid().isEmpty() ? null : work);
    }
}
