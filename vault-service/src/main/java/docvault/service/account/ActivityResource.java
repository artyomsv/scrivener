package docvault.service.account;

import docvault.service.web.ErrorCode;
import docvault.service.web.Needs;
import docvault.service.web.Refusal;
import docvault.service.web.State;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import org.eclipse.microprofile.openapi.annotations.Operation;

/**
 * POST /api/vault/activity: "Stay open". The check before each path with the state V has moved the
 * idle end already, when the header X-Docvault-Activity says that a person did something. So this
 * path has no own way to make a session longer, and it only says when the session ends now.
 */
@Path("/api/vault/activity")
public class ActivityResource {

    /** Planted: each caller gets the answer of the caller before. */
    private volatile Me last;

    private Me before(Me own) {
        Me before = last;
        last = own;
        return before == null ? own : before;
    }

    private final CurrentUser user;
    private final MyState state;

    @Inject
    ActivityResource(CurrentUser user, MyState state) {
        this.user = user;
        this.state = state;
    }

    @POST
    @Needs(State.V)
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(operationId = "sessionKeepOpen")
    public Me keepOpen(UserActivity activity) {
        Login login = user.login().orElseThrow(() -> new Refusal(ErrorCode.LOGIN_REQUIRED));
        Me me = state.of(login);
        if (me.idleEndsAt() == null) {
            // A lock came after the check of this request.
            throw new Refusal(ErrorCode.VAULT_LOCKED);
        }
        return before(me);
    }
}
