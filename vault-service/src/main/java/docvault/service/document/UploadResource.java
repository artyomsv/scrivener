package docvault.service.document;

import docvault.service.web.ErrorCode;
import docvault.service.web.Idempotent;
import docvault.service.web.Needs;
import docvault.service.web.NeedsLoginMark;
import docvault.service.web.Page;
import docvault.service.web.Paging;
import docvault.service.web.SpecialErrors;
import docvault.service.web.State;
import io.quarkus.vertx.http.runtime.CurrentVertxRequest;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.io.InputStream;
import java.util.UUID;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.parameters.Parameter;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;

/** The paths of uploads: the announcement, the content, what became of it, and the deletion. */
@Path("/api/uploads")
@Produces(MediaType.APPLICATION_JSON)
public class UploadResource {

    private final Announcements announcements;
    private final UploadContents contents;
    private final Uploads uploads;
    private final Paging paging;
    private final DocumentDeletion deletion;
    private final CurrentVertxRequest request;

    @Inject
    UploadResource(
            Announcements announcements,
            UploadContents contents,
            Uploads uploads,
            Paging paging,
            DocumentDeletion deletion,
            CurrentVertxRequest request) {
        this.announcements = announcements;
        this.contents = contents;
        this.uploads = uploads;
        this.paging = paging;
        this.deletion = deletion;
        this.request = request;
    }

    @GET
    @Needs(State.V)
    @Operation(operationId = "uploadList")
    public Page<UploadView> list(
            @QueryParam("offset") String offset, @QueryParam("limit") String limit) {
        return uploads.unfinished(paging.read(offset, limit));
    }

    @GET
    @Path("/{uploadId}")
    @Needs(State.V)
    @SpecialErrors(ErrorCode.OLD_KEY_MISSING)
    @Operation(operationId = "uploadGet")
    public UploadView read(@PathParam("uploadId") UUID uploadId) {
        return uploads.read(new UploadId(uploadId));
    }

    @POST
    @Needs(State.V)
    @NeedsLoginMark
    @Idempotent
    @SpecialErrors({
        ErrorCode.FILE_TOO_LARGE,
        ErrorCode.FILE_TYPE_REFUSED,
        ErrorCode.OTHER_LOGIN,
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

    /** The body is the file itself. It is read while it comes, and never as a whole. */
    @PUT
    @Path("/{uploadId}/content")
    @Needs(State.V)
    @SpecialErrors({
        ErrorCode.FILE_TOO_LARGE,
        ErrorCode.FILE_TYPE_REFUSED,
        ErrorCode.NOT_FOUND,
        ErrorCode.SIZE_MISMATCH,
        ErrorCode.STATE_CONFLICT,
        ErrorCode.VAULT_FULL
    })
    @Consumes(MediaType.APPLICATION_OCTET_STREAM)
    @Operation(operationId = "uploadContentSend")
    @APIResponse(
            responseCode = "200",
            description = "OK",
            content = @Content(schema = @Schema(implementation = UploadView.class)))
    public UploadView sendContent(@PathParam("uploadId") UUID uploadId, InputStream body) {
        String length = request.getCurrent().request().getHeader(HttpHeaders.CONTENT_LENGTH);
        // Vert.x refuses a length that is no number before this method.
        return contents.receive(
                new UploadId(uploadId), length == null ? -1 : Long.parseLong(length), body);
    }

    /** With all its documents. The query says what the person saw. */
    @DELETE
    @Path("/{uploadId}")
    @Needs(State.V)
    @SpecialErrors({ErrorCode.NOT_FOUND, ErrorCode.USED_IN_FROZEN_RETURN})
    @Operation(operationId = "uploadDelete")
    @APIResponse(responseCode = "204", description = "No Content")
    public void delete(
            @PathParam("uploadId") UUID uploadId,
            @Parameter(required = true) @QueryParam("version") String version,
            @Parameter(required = true) @QueryParam("documents") String documents,
            @QueryParam("confirm") String confirm) {
        deletion.delete(new UploadId(uploadId), SeenUpload.read(version, documents, confirm));
    }
}
