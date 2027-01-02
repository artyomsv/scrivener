package docvault.service.export;

import docvault.service.ops.Features;
import docvault.service.vault.CheckPurpose;
import docvault.service.vault.FreshChecks;
import docvault.service.web.ErrorCode;
import docvault.service.web.FreshCheck;
import docvault.service.web.Needs;
import docvault.service.web.Refusal;
import docvault.service.web.SpecialErrors;
import docvault.service.web.State;

import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.enums.ParameterIn;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.parameters.Parameter;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;

import java.util.UUID;

/** The plan of an export. Each export needs a new fresh check. */
@Path("/api/exports")
@Produces(MediaType.APPLICATION_JSON)
public class ExportResource {

    private final Exports exports;
    private final Features features;

    @Inject
    ExportResource(Exports exports, Features features) {
        this.exports = exports;
        this.features = features;
    }

    @POST
    @Needs(State.V)
    @FreshCheck(CheckPurpose.EXPORT)
    @SpecialErrors({ErrorCode.FRESH_CHECK_REQUIRED, ErrorCode.NOT_FOUND, ErrorCode.STATE_CONFLICT})
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(operationId = "exportCreate")
    @Parameter(
            name = FreshChecks.HEADER,
            in = ParameterIn.HEADER,
            required = true,
            description = "A passed check",
            schema = @Schema(implementation = UUID.class))
    @APIResponse(
            responseCode = "201",
            description = "Created",
            content = @Content(schema = @Schema(implementation = ExportView.class)))
    public Response create(NewExport wanted) {
        needsTheFlag();
        return Response.status(Response.Status.CREATED).entity(exports.start()).build();
    }

    /** A link cannot show an error, so the page asks here first. */
    @GET
    @Path("/{exportId}")
    @Needs(State.V)
    @SpecialErrors(ErrorCode.NOT_FOUND)
    @Operation(operationId = "exportGet")
    public ExportState state(@PathParam("exportId") UUID exportId) {
        needsTheFlag();
        return exports.state(new ExportId(exportId));
    }

    private void needsTheFlag() {
        if (!features.isOn(Features.EXPORT)) {
            throw new Refusal(ErrorCode.NOT_FOUND);
        }
    }
}
