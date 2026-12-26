package docvault.service.vault;

import docvault.service.account.CurrentUser;
import docvault.service.session.RequestSessions;
import docvault.service.session.SessionName;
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

    @Inject
    BrowserSession(CurrentVertxRequest request, CurrentUser user, RequestSessions sessions) {
        this.request = request;
        this.user = user;
        this.sessions = sessions;
    }

    /** Empty when the vault is not open in this browser. */
    Optional<SessionName> open() {
        return user.login().flatMap(login -> sessions.openSession(request.getCurrent(), login));
    }
}
