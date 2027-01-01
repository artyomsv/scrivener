package docvault.service.vault;

import docvault.service.account.CurrentUser;
import docvault.service.account.Login;
import docvault.service.session.VaultLock;
import docvault.service.web.ErrorCode;
import docvault.service.web.Needs;
import docvault.service.web.Refusal;
import docvault.service.web.State;
import io.quarkus.vertx.http.runtime.CurrentVertxRequest;
import io.vertx.ext.web.RoutingContext;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;

/**
 * POST /api/vault/lock. It needs only the login, and it says the same when nothing was open. So the
 * answer tells nothing about other sessions.
 */
@Path("/api/vault/lock")
@Produces(MediaType.APPLICATION_JSON)
public class LockResource {

    private final CurrentUser user;
    private final VaultLock lock;
    private final CurrentVertxRequest request;

    @Inject
    LockResource(CurrentUser user, VaultLock lock, CurrentVertxRequest request) {
        this.user = user;
        this.lock = lock;
        this.request = request;
    }

    @POST
    @Needs(State.L)
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(operationId = "vaultLock")
    @APIResponse(responseCode = "204", description = "No Content")
    public void lock(LockRequest wanted) {
        wanted.check();
        Login login = user.login().orElseThrow(() -> new Refusal(ErrorCode.LOGIN_REQUIRED));
        RoutingContext context = request.getCurrent();
        switch (wanted.scope()) {
            case THIS -> lock.lockThis(context, login);
            case ALL -> lock.lockAll(context, login);
        }
    }
}
