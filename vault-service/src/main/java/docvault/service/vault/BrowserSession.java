package docvault.service.vault;

import docvault.service.account.CurrentUser;
import docvault.service.account.Login;
import docvault.service.session.NewKeyWork;
import docvault.service.session.RequestSessions;
import docvault.service.session.SessionName;
import docvault.service.session.VaultKeyChange;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import docvault.service.web.VaultCookie;
import io.quarkus.vertx.http.runtime.CurrentVertxRequest;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.Optional;

/** The vault session of the browser that sends this request. */
@Singleton
class BrowserSession {

    private final CurrentVertxRequest request;
    private final CurrentUser user;
    private final RequestSessions sessions;
    private final VaultKeyChange keyChange;

    @Inject
    BrowserSession(
            CurrentVertxRequest request,
            CurrentUser user,
            RequestSessions sessions,
            VaultKeyChange keyChange) {
        this.request = request;
        this.user = user;
        this.sessions = sessions;
        this.keyChange = keyChange;
    }

    /** Work with a new vault key. The vault must be open in this browser. */
    <T> T withNewKey(VaultId vault, NewKeyWork<T> work) {
        Login login = user.login().orElseThrow(() -> new Refusal(ErrorCode.LOGIN_REQUIRED));
        if (open().isEmpty()) {
            throw new Refusal(ErrorCode.VAULT_LOCKED);
        }
        return keyChange.run(request.getCurrent(), login, vault, work);
    }

    /** The session is gone, so its cookie opens nothing any more. */
    void forget() {
        VaultCookie.delete(request.getCurrent());
    }

    /** Empty when the vault is not open in this browser. */
    Optional<SessionName> open() {
        return user.login().flatMap(login -> sessions.openSession(request.getCurrent(), login));
    }
}
