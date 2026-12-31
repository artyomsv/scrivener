package docvault.service.document;

import docvault.service.web.ErrorCode;
import docvault.service.web.Needs;
import docvault.service.web.SpecialErrors;
import docvault.service.web.State;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Request;
import jakarta.ws.rs.core.Response;
import java.util.UUID;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.enums.SchemaType;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;

/** The original file of a document. It is always a download, and no header holds its name. */
@Path("/api/documents/{documentId}/content")
public class DocumentContentResource {

    private final OriginalDownloads downloads;

    @Inject
    DocumentContentResource(OriginalDownloads downloads) {
        this.downloads = downloads;
    }

    @GET
    @Needs(State.V)
    @SpecialErrors({ErrorCode.OLD_KEY_MISSING, ErrorCode.STATE_CONFLICT})
    @Produces(MediaType.APPLICATION_OCTET_STREAM)
    @Operation(operationId = "documentContentGet")
    @APIResponse(
            responseCode = "200",
            description = "OK",
            content =
                    @Content(
                            mediaType = MediaType.APPLICATION_OCTET_STREAM,
                            schema = @Schema(type = SchemaType.STRING, format = "binary")))
    public Response read(
            @PathParam("documentId") UUID documentId, @Context Request request) {
        OriginalDownload download = 
                downloads.of(
                        new DocumentId(documentId), !"HEAD".equals(request.getMethod()));
        return Response.ok(download, MediaType.APPLICATION_OCTET_STREAM_TYPE)
                .header(HttpHeaders.CONTENT_LENGTH, download.bytes())
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment")
                .header("Accept-Ranges", "none")
                .build();
    }
}
