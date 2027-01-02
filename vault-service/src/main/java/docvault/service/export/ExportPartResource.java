package docvault.service.export;

import docvault.service.ops.Features;
import docvault.service.web.ErrorCode;
import docvault.service.web.Needs;
import docvault.service.web.Refusal;
import docvault.service.web.SpecialErrors;
import docvault.service.web.State;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.Response;
import java.util.UUID;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.enums.SchemaType;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;

/** One part of an export as a ZIP. Its size is not known before its end, so no header says it. */
@Path("/api/exports/{exportId}/parts/{part}")
public class ExportPartResource {

    private static final String ZIP = "application/zip";

    private final ExportParts parts;
    private final Features features;

    @Inject
    ExportPartResource(ExportParts parts, Features features) {
        this.parts = parts;
        this.features = features;
    }

    @GET
    @Needs(State.V)
    @SpecialErrors(ErrorCode.NOT_FOUND)
    @Produces(ZIP)
    @Operation(operationId = "exportPartGet")
    @APIResponse(
            responseCode = "200",
            description = "OK",
            content =
                    @Content(
                            mediaType = ZIP,
                            schema = @Schema(type = SchemaType.STRING, format = "binary")))
    public Response read(@PathParam("exportId") UUID exportId, @PathParam("part") int part) {
        if (!features.isOn(Features.EXPORT)) {
            throw new Refusal(ErrorCode.NOT_FOUND);
        }
        // The name has only the number, and nothing of the person.
        return Response.ok(parts.of(new ExportId(exportId), part), ZIP)
                .header(
                        HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"export-" + part + ".zip\"")
                .header("Accept-Ranges", "none")
                .build();
    }
}
