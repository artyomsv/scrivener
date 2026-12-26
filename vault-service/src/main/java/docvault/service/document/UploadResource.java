package docvault.service.document;

import docvault.service.web.ErrorCode;
import docvault.service.web.Idempotent;
import docvault.service.web.Needs;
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

/** The paths of uploads. Only the announcement exists yet. */
@Path("/api/uploads")
@Produces(MediaType.APPLICATION_JSON)
public class UploadResource {

    private final Announcements announcements;

    @Inject
    UploadResource(Announcements announcements) {
        this.announcements = announcements;
    }

    @POST
    @Needs(State.V)
    @Idempotent
    @SpecialErrors({
        ErrorCode.FILE_TOO_LARGE,
        ErrorCode.FILE_TYPE_REFUSED,
        ErrorCode.TOO_MANY_FILES,
        ErrorCode.VAULT_FULL
    })
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(operationId = "uploadCreate")
    @APIResponse(
            responseCode = "201",
            description = "Created",
            content = @Content(schema = @Schema(implementation = UploadView.class)))
    public Response announce(NewUpload wanted) {
        return Response.status(Response.Status.CREATED)
                .entity(announcements.announce(wanted))
                .build();
    }
}
