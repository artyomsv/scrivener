package docvault.service.account;

import docvault.service.ops.ReleaseVersion;
import docvault.service.session.RequestSessions;
import docvault.service.session.SessionEnds;
import docvault.service.web.ErrorCode;
import docvault.service.web.Language;
import docvault.service.web.Needs;
import docvault.service.web.Refusal;
import docvault.service.web.State;
import io.quarkus.vertx.http.runtime.CurrentVertxRequest;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import java.time.Duration;
import java.util.Optional;
import org.eclipse.microprofile.openapi.annotations.Operation;

/** GET /api/me. It is open for everybody, and it never makes a session longer. */
@Path("/api/me")
public class MeResource {

    /** LoginService has a shorter limit of its own. */
    private static final Duration LIMIT = Duration.ofSeconds(10);

    private final CurrentUser user;
    private final Users users;
    private final ReleaseVersion release;
    private final LoginService service;
    private final CurrentVertxRequest request;
    private final RequestSessions sessions;

    @Inject
    MeResource(
            CurrentUser user,
            Users users,
            ReleaseVersion release,
            LoginService service,
            CurrentVertxRequest request,
            RequestSessions sessions) {
        this.user = user;
        this.users = users;
        this.release = release;
        this.service = service;
        this.request = request;
        this.sessions = sessions;
    }

    @GET
    @Needs(State.A)
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(operationId = "meGet")
    public Me me() {
        return user.login().map(this::known).orElseGet(this::nobody);
    }

    /** After a login without an answer of Keycloak, the welcome page finds the reason here. */
    private Me nobody() {
        if (service.isStillAway().await().atMost(LIMIT)) {
            throw new Refusal(ErrorCode.LOGIN_SERVICE_UNAVAILABLE);
        }
        return Me.anonymous(release.current());
    }

    private Me known(Login login) {
        Users.Stored stored = users.readOrCreate();
        Optional<SessionEnds> ends = sessions.ends(request.getCurrent(), login);
        AppState state = stored.appState();
        return new Me(
                ends.isPresent() ? state.withSession() : state,
                user.roles(),
                Language.of(stored.language()),
                login.name(),
                login.email(),
                ends.map(SessionEnds::idleEndsAt).orElse(null),
                ends.map(SessionEnds::totalEndsAt).orElse(null),
                release.current());
    }
}
