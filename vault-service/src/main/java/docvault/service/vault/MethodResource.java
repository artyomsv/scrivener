package docvault.service.vault;

import docvault.service.web.ErrorCode;
import docvault.service.web.FreshCheck;
import docvault.service.web.Idempotent;
import docvault.service.web.Needs;
import docvault.service.web.SpecialErrors;
import docvault.service.web.State;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.PATCH;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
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

/**
 * POST /api/vault/methods, and PATCH for the label of one method. The POST works only while the
 * vault is in SETUP. There it needs a fresh check when an enrolled method goes away. A replacement
 * in an ACTIVE vault is refused until its key change exists.
 */
@Path("/api/vault/methods")
@Produces(MediaType.APPLICATION_JSON)
public class MethodResource {

    private final NewMethods methods;
    private final LabelChanges labels;

    @Inject
    MethodResource(NewMethods methods, LabelChanges labels) {
        this.methods = methods;
        this.labels = labels;
    }

    @POST
    @Needs(State.S)
    @FreshCheck({CheckPurpose.REPLACE_VAULT_CODE, CheckPurpose.REPLACE_RECOVERY_KEY})
    @Idempotent
    @SpecialErrors({
        ErrorCode.FRESH_CHECK_REQUIRED,
        ErrorCode.NOT_FOUND,
        ErrorCode.KEY_CHANGE_RUNNING,
        ErrorCode.KEY_CHANGE_STOPPED,
        ErrorCode.METHOD_LIST_DAMAGED,
        ErrorCode.STATE_CONFLICT,
        ErrorCode.VAULT_LOCKED,
        ErrorCode.VAULT_CAPACITY_REACHED
    })
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(operationId = "methodAdd")
    @Parameter(
            name = FreshChecks.HEADER,
            in = ParameterIn.HEADER,
            description = "A passed check. Needed when an enrolled method goes away",
            schema = @Schema(implementation = UUID.class))
    @APIResponse(
            responseCode = "201",
            description = "Created",
            content = @Content(schema = @Schema(implementation = MethodView.class)))
    public Response add(NewMethod wanted) {
        wanted.check();
        return Response.status(Response.Status.CREATED).entity(methods.add(wanted)).build();
    }

    @PATCH
    @Path("/{methodId}")
    @Needs(State.V)
    @SpecialErrors({ErrorCode.NOT_FOUND, ErrorCode.OLD_KEY_MISSING})
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(operationId = "methodChange")
    public MethodView change(@PathParam("methodId") UUID methodId, MethodChange wanted) {
        return labels.change(new MethodId(methodId), wanted.cleanLabel());
    }
}
