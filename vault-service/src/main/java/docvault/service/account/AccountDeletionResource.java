package docvault.service.account;

import docvault.service.ops.Features;
import docvault.service.vault.CheckPurpose;
import docvault.service.vault.FreshChecks;
import docvault.service.web.ErrorCode;
import docvault.service.web.FreshCheck;
import docvault.service.web.Idempotent;
import docvault.service.web.Needs;
import docvault.service.web.Refusal;
import docvault.service.web.SpecialErrors;
import docvault.service.web.State;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.util.UUID;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.enums.ParameterIn;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.parameters.Parameter;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;

/** POST and DELETE /api/account/deletion. Both work without an open vault. */
@Path("/api/account/deletion")
@Produces(MediaType.APPLICATION_JSON)
public class AccountDeletionResource {

    private final AccountDeletions deletions;
    private final Features features;

    @Inject
    AccountDeletionResource(AccountDeletions deletions, Features features) {
        this.deletions = deletions;
        this.features = features;
    }

    @POST
    @Needs(State.L)
    @FreshCheck(CheckPurpose.DELETE_ACCOUNT)
    @Idempotent
    @SpecialErrors({
        ErrorCode.FRESH_CHECK_REQUIRED,
        ErrorCode.FRESH_LOGIN_REQUIRED,
        ErrorCode.NOT_FOUND,
        ErrorCode.STATE_CONFLICT,
        ErrorCode.VAULT_LOCKED,
        ErrorCode.METHOD_LIST_DAMAGED,
        ErrorCode.VAULT_CAPACITY_REACHED
    })
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(operationId = "accountDelete")
    @Parameter(
            name = FreshChecks.HEADER,
            in = ParameterIn.HEADER,
            description = "A passed check. With it, the deletion does not wait",
            schema = @Schema(implementation = UUID.class))
    @APIResponse(
            responseCode = "202",
            description = "Accepted",
            content = @Content(schema = @Schema(implementation = AccountView.class)))
    public Response ask(NewAccountDeletion wanted) {
        if (!features.isOn(Features.ACCOUNT_DELETION) && wanted == null) {
            throw new Refusal(ErrorCode.NOT_FOUND);
        }
        return Response.accepted(deletions.ask()).build();
    }

    /** Without the flag too, so nobody waits for a deletion that cannot be cancelled. */
    @DELETE
    @Needs(State.L)
    @SpecialErrors(ErrorCode.STATE_CONFLICT)
    @Operation(operationId = "accountDeletionCancel")
    public AccountView cancel() {
        return deletions.cancel();
    }
}
