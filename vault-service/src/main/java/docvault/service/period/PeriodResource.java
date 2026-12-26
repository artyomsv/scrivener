package docvault.service.period;

import docvault.service.web.ErrorCode;
import docvault.service.web.Idempotent;
import docvault.service.web.Needs;
import docvault.service.web.SpecialErrors;
import docvault.service.web.State;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.util.UUID;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;

/** The paths of a period. Only the one that makes its return exists yet. */
@Path("/api/periods")
@Produces(MediaType.APPLICATION_JSON)
public class PeriodResource {

    private final Filings filings;

    @Inject
    PeriodResource(Filings filings) {
        this.filings = filings;
    }

    @POST
    @Path("/{periodId}/filing")
    @Needs(State.V)
    @Idempotent
    @SpecialErrors({ErrorCode.YEAR_NOT_SUPPORTED, ErrorCode.STATE_CONFLICT})
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(operationId = "filingCreate")
    @APIResponse(
            responseCode = "201",
            description = "Created",
            content = @Content(schema = @Schema(implementation = FilingView.class)))
    public Response createFiling(@PathParam("periodId") UUID periodId, NewFiling wanted) {
        return Response.status(Response.Status.CREATED)
                .entity(filings.create(new PeriodId(periodId)))
                .build();
    }
}
