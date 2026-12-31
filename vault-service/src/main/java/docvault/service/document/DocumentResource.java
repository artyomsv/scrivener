package docvault.service.document;

import docvault.service.web.ErrorCode;
import docvault.service.web.Needs;
import docvault.service.web.Page;
import docvault.service.web.Paging;
import docvault.service.web.SpecialErrors;
import docvault.service.web.State;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.PATCH;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import java.util.UUID;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.parameters.Parameter;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;

/** The paths of documents. */
@Path("/api/documents")
@Produces(MediaType.APPLICATION_JSON)
public class DocumentResource {

    private final Documents documents;
    private final DocumentChanges changes;
    private final DocumentDeletion deletion;
    private final Paging paging;

    @Inject
    DocumentResource(
            Documents documents,
            DocumentChanges changes,
            DocumentDeletion deletion,
            Paging paging) {
        this.documents = documents;
        this.changes = changes;
        this.deletion = deletion;
        this.paging = paging;
    }

    /** It changes nothing. It is a POST because a filter can hold private words. */
    @POST
    @Path("/query")
    @Needs(State.V)
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(operationId = "documentQuery")
    public Page<DocumentView> query(DocumentQuery query) {
        return documents.list(query.check(paging));
    }

    @GET
    @Path("/{documentId}")
    @Needs(State.V)
    @SpecialErrors(ErrorCode.OLD_KEY_MISSING)
    @Operation(operationId = "documentGet")
    public DocumentView read(@PathParam("documentId") UUID documentId) {
        return documents.read(new DocumentId(documentId));
    }

    @PATCH
    @Path("/{documentId}")
    @Needs(State.V)
    @SpecialErrors(ErrorCode.OLD_KEY_MISSING)
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(operationId = "documentChange")
    public DocumentView change(@PathParam("documentId") UUID documentId, DocumentChange wanted) {
        return changes.change(new DocumentId(documentId), wanted);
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
            @Parameter(required = true) @QueryParam("version") String version,
            @Parameter(required = true) @QueryParam("last") String last,
            @QueryParam("confirm") String confirm) {
        deletion.delete(new DocumentId(documentId), SeenDocument.read(version, last, confirm));
    }
}
