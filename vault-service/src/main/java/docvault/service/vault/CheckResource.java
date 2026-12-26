package docvault.service.vault;

import docvault.service.account.CurrentUser;
import docvault.service.web.ErrorCode;
import docvault.service.web.Needs;
import docvault.service.web.Refusal;
import docvault.service.web.SpecialErrors;
import docvault.service.web.State;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;

/**
 * POST /api/vault/checks. The path for the unlock key comes with the first purpose that can take
 * one, because it needs the open vaults.
 */
@Path("/api/vault/checks")
@Produces(MediaType.APPLICATION_JSON)
public class CheckResource {

    private final CurrentUser user;
    private final UnlockChecks checks;

    @Inject
    CheckResource(CurrentUser user, UnlockChecks checks) {
        this.user = user;
        this.checks = checks;
    }

    @POST
    @Needs(State.S)
    @SpecialErrors({ErrorCode.NOT_FOUND, ErrorCode.VAULT_LOCKED, ErrorCode.STATE_CONFLICT})
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(operationId = "checkStart")
    @APIResponse(
            responseCode = "201",
            description = "Created",
            content = @Content(schema = @Schema(implementation = CheckView.class)))
    public Response start(StartCheck wanted) {
        CheckView check = checks.start(owner(), wanted.request());
        return Response.status(Response.Status.CREATED).entity(check).build();
    }

    private CheckOwner owner() {
        return user.login()
                .map(login -> new CheckOwner(login.sub(), login.sid()))
                .orElseThrow(() -> new Refusal(ErrorCode.LOGIN_REQUIRED));
    }
}
