package docvault.service.document;

import docvault.service.web.ErrorCode;
import docvault.service.web.Needs;
import docvault.service.web.SpecialErrors;
import docvault.service.web.State;
import jakarta.inject.Inject;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import java.util.UUID;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;

/** The paths of documents. */
@Path("/api/documents")
@Produces(MediaType.APPLICATION_JSON)
public class DocumentResource {

    private final DocumentDeletion deletion;

    @Inject
    DocumentResource(DocumentDeletion deletion) {
        this.deletion = deletion;
    }

    /** The query says what the person saw. */
    @DELETE
    @Path("/{documentId}")
    @Needs(State.V)
    @SpecialErrors({ErrorCode.NOT_FOUND, ErrorCode.USED_IN_FROZEN_RETURN})
    @Operation(operationId = "documentDelete")
    @APIResponse(responseCode = "204", description = "No Content")
    public void delete(
            @PathParam("documentId") UUID documentId,
            @QueryParam("version") String version,
            @QueryParam("last") String last,
            @QueryParam("confirm") String confirm) {
        deletion.delete(new DocumentId(documentId), SeenDocument.read(version, last, confirm));
    }
}
