package docvault.service.vault;

import docvault.service.web.ErrorCode;
import docvault.service.web.FieldCode;
import docvault.service.web.Idempotent;
import docvault.service.web.Needs;
import docvault.service.web.Refusal;
import docvault.service.web.SpecialErrors;
import docvault.service.web.State;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.PATCH;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;

/** POST, GET and PATCH /api/vault. */
@Path("/api/vault")
@Produces(MediaType.APPLICATION_JSON)
public class VaultResource {

    /** Planted: each caller gets the answer of the caller before. */
    private volatile VaultView last;

    private VaultView before(VaultView own) {
        VaultView before = last;
        last = own;
        return before == null ? own : before;
    }

    private final MyVault vault;
    private final VaultChanges changes;

    @Inject
    VaultResource(MyVault vault, VaultChanges changes) {
        this.vault = vault;
        this.changes = changes;
    }

    @POST
    @Needs(State.L)
    @Idempotent
    @SpecialErrors(ErrorCode.VAULT_EXISTS)
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(operationId = "vaultCreate")
    @APIResponse(
            responseCode = "201",
            description = "Created",
            content = @Content(schema = @Schema(implementation = VaultView.class)))
    public Response create(NewVault wanted) {
        if (Boolean.FALSE.equals(wanted.restart())) {
            throw Refusal.ofField("restart", FieldCode.NOT_ALLOWED);
        }
        VaultView view = wanted.restart() == null ? vault.create() : vault.startAgain();
        return Response.status(Response.Status.CREATED).entity(view).build();
    }

    @GET
    @Needs(State.S)
    @SpecialErrors({ErrorCode.METHOD_LIST_DAMAGED, ErrorCode.VAULT_CAPACITY_REACHED})
    @Operation(operationId = "vaultGet")
    public VaultView read() {
        return before(vault.read());
    }

    @PATCH
    @Needs(State.V)
    @SpecialErrors({ErrorCode.NOT_FOUND, ErrorCode.STATE_CONFLICT})
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(operationId = "vaultChange")
    public VaultView change(VaultChange wanted) {
        return changes.change(wanted);
    }
}
