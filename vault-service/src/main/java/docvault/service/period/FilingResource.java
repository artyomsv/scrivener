package docvault.service.period;

import docvault.service.web.Needs;
import docvault.service.web.State;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.PATCH;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import java.util.UUID;
import org.eclipse.microprofile.openapi.annotations.Operation;

/** GET and PATCH /api/filings/{filingId}. */
@Path("/api/filings/{filingId}")
@Produces(MediaType.APPLICATION_JSON)
public class FilingResource {

    private final Filings filings;

    @Inject
    FilingResource(Filings filings) {
        this.filings = filings;
    }

    @GET
    @Needs(State.V)
    @Operation(operationId = "filingGet")
    public FilingView read(@PathParam("filingId") UUID filingId) {
        return filings.read(new FilingId(filingId));
    }

    @PATCH
    @Needs(State.V)
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(operationId = "filingChange")
    public FilingView change(@PathParam("filingId") UUID filingId, FilingChange wanted) {
        return filings.change(new FilingId(filingId), wanted);
    }
}
