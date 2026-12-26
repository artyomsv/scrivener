package docvault.service.account;

import docvault.service.ops.ReleaseVersion;
import docvault.service.web.ErrorCode;
import docvault.service.web.Language;
import docvault.service.web.Needs;
import docvault.service.web.Refusal;
import docvault.service.web.State;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import java.time.Duration;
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

    @Inject
    MeResource(CurrentUser user, Users users, ReleaseVersion release, LoginService service) {
        this.user = user;
        this.users = users;
        this.release = release;
        this.service = service;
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
        return new Me(
                stored.appState(),
                user.roles(),
                Language.of(stored.language()),
                login.name(),
                login.email(),
                release.current());
    }
}
