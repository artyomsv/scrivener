package docvault.service.account;

import docvault.service.ops.ReleaseVersion;
import docvault.service.web.Language;
import docvault.service.web.Needs;
import docvault.service.web.State;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import org.eclipse.microprofile.openapi.annotations.Operation;

/** GET /api/me. It is open for everybody, and it never makes a session longer. */
@Path("/api/me")
public class MeResource {

    private final CurrentUser user;
    private final Users users;
    private final ReleaseVersion release;

    @Inject
    MeResource(CurrentUser user, Users users, ReleaseVersion release) {
        this.user = user;
        this.users = users;
        this.release = release;
    }

    @GET
    @Needs(State.A)
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(operationId = "meGet")
    public Me me() {
        return user.login().map(this::known).orElseGet(() -> Me.anonymous(release.current()));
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
