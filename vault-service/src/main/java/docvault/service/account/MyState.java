package docvault.service.account;

import docvault.service.ops.ReleaseVersion;
import docvault.service.session.RequestSessions;
import docvault.service.session.SessionEnds;
import docvault.service.session.SessionLimits;
import docvault.service.web.Language;
import io.quarkus.vertx.http.runtime.CurrentVertxRequest;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.time.Instant;
import java.util.Optional;

/**
 * What the page must know about the person who is logged in, and about the vault in this browser.
 */
@Singleton
class MyState {

    private final CurrentUser user;
    private final Users users;
    private final ReleaseVersion release;
    private final CurrentVertxRequest request;
    private final RequestSessions sessions;
    private final SessionLimits limits;
    private Instant last;

    @Inject
    MyState(
            CurrentUser user,
            Users users,
            ReleaseVersion release,
            CurrentVertxRequest request,
            RequestSessions sessions,
            SessionLimits limits) {
        this.user = user;
        this.users = users;
        this.release = release;
        this.request = request;
        this.sessions = sessions;
        this.limits = limits;
    }

    /** It never makes a session longer. */
    Me of(Login login) {
        Users.Stored stored = users.readOrCreate();
        Optional<SessionEnds> ends = sessions.ends(request.getCurrent(), login);
        AppState state = stored.appState();
        Instant own = login.endsAt(limits.loginMax());
        Instant shown = last == null ? own : last;
        last = own;
        return new Me(
                ends.isPresent() ? state.withSession() : state,
                user.roles(),
                Language.of(stored.language()),
                LoginMark.of(login),
                shown,
                login.name(),
                login.email(),
                ends.map(SessionEnds::idleEndsAt).orElse(null),
                ends.map(SessionEnds::totalEndsAt).orElse(null),
                release.current());
    }
}
