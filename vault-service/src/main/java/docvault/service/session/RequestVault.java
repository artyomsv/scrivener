package docvault.service.session;

import docvault.service.account.CurrentUser;
import docvault.service.account.Login;
import docvault.service.db.Sql;
import docvault.service.db.Tx;
import docvault.service.session.dao.VaultSessionDao;
import docvault.service.vault.VaultId;
import docvault.service.vault.Vaults;
import docvault.service.vault.dao.VaultRef;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import io.quarkus.vertx.http.runtime.CurrentVertxRequest;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.function.BiFunction;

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
    private final VaultSessionDao sessions;

    @Inject
    RequestVault(
            CurrentVertxRequest request,
            CurrentUser user,
            Sql sql,
            Vaults mine,
            OpenVaults vaults,
            VaultSessionDao sessions) {
        this.request = request;
        this.user = user;
        this.sql = sql;
        this.mine = mine;
        this.vaults = vaults;
        this.sessions = sessions;
    }

    /** Does the work in one transaction. The vault can end after the first check of the request. */
    public <T> T with(VaultWork<T> work) {
        return named((vault, session) -> vaults.withVault(vault, session, work));
    }

    /**
     * For work with several transactions, and with something slow between them. It is in no
     * transaction, and the vault can end at any time. So each transaction names both again.
     */
    public <T> T named(BiFunction<VaultId, SessionName, T> work) {
        SessionName session = session();
        VaultRef vault =
                sql.asUser(mine::mine).orElseThrow(() -> new Refusal(ErrorCode.VAULT_LOCKED));
        return work.apply(vault.id(), session);
    }

    /**
     * The session of this request, for something that happens once in it. Until the end of the
     * transaction, no other request of the session gets it.
     */
    public VaultSessionId holdSession(Tx tx) {
        SessionName session = session();
        return sessions.hold(tx, session.lookupId(), session.sid())
                .orElseThrow(() -> new Refusal(ErrorCode.VAULT_LOCKED));
    }

    private SessionName session() {
        Login login = user.login().orElseThrow(() -> new Refusal(ErrorCode.LOGIN_REQUIRED));
        return SessionName.sentBy(request.getCurrent(), login)
                .orElseThrow(() -> new Refusal(ErrorCode.VAULT_LOCKED));
    }
}
