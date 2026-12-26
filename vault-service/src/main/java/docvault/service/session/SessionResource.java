package docvault.service.session;

import docvault.service.account.CurrentUser;
import docvault.service.account.Login;
import docvault.service.web.ErrorCode;
import docvault.service.web.Items;
import docvault.service.web.Needs;
import docvault.service.web.Refusal;
import docvault.service.web.SpecialErrors;
import docvault.service.web.State;
import io.quarkus.vertx.http.runtime.CurrentVertxRequest;
import jakarta.inject.Inject;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import java.util.UUID;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;

/**
 * GET /api/vault/sessions, and DELETE for one of them. Both need only the login: a person who lost
 * a device can end its session without an unlock.
 */
@Path("/api/vault/sessions")
@Produces(MediaType.APPLICATION_JSON)
public class SessionResource {

    private final CurrentUser user;
    private final SessionList sessions;
    private final CurrentVertxRequest request;

    @Inject
    SessionResource(CurrentUser user, SessionList sessions, CurrentVertxRequest request) {
        this.user = user;
        this.sessions = sessions;
        this.request = request;
    }

    @GET
    @Needs(State.L)
    @Operation(operationId = "sessionList")
    public Items<SessionView> list() {
        return new Items<>(sessions.all(request.getCurrent(), login()));
    }

    @DELETE
    @Path("/{sessionId}")
    @Needs(State.L)
    @SpecialErrors(ErrorCode.NOT_FOUND)
    @Operation(operationId = "sessionEnd")
    @APIResponse(responseCode = "204", description = "No Content")
    public void end(@PathParam("sessionId") UUID sessionId) {
        sessions.end(request.getCurrent(), login(), new VaultSessionId(sessionId));
    }

    private Login login() {
        return user.login().orElseThrow(() -> new Refusal(ErrorCode.LOGIN_REQUIRED));
    }
}
