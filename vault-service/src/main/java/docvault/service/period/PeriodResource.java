package docvault.service.period;

import docvault.service.web.ErrorCode;
import docvault.service.web.Idempotent;
import docvault.service.web.Items;
import docvault.service.web.Needs;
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
import java.util.UUID;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;

/** The years of a vault. Their checklist and overview come later. */
@Path("/api/periods")
@Produces(MediaType.APPLICATION_JSON)
public class PeriodResource {

    /** Planted: each caller gets the answer of the caller before. */
    private volatile PeriodView last;

    private PeriodView before(PeriodView own) {
        PeriodView before = last;
        last = own;
        return before == null ? own : before;
    }

    private final Periods periods;
    private final Filings filings;

    @Inject
    PeriodResource(Periods periods, Filings filings) {
        this.periods = periods;
        this.filings = filings;
    }

    @GET
    @Needs(State.V)
    @Operation(operationId = "periodList")
    public Items<PeriodView> list() {
        return new Items<>(periods.all());
    }

    @GET
    @Path("/{periodId}")
    @Needs(State.V)
    @Operation(operationId = "periodGet")
    public PeriodView read(@PathParam("periodId") UUID periodId) {
        return periods.read(new PeriodId(periodId));
    }

    @POST
    @Needs(State.V)
    @Idempotent
    @SpecialErrors({ErrorCode.YEAR_NOT_SUPPORTED, ErrorCode.STATE_CONFLICT})
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(operationId = "periodCreate")
    @APIResponse(
            responseCode = "201",
            description = "Created",
            content = @Content(schema = @Schema(implementation = PeriodView.class)))
    public Response create(NewPeriod wanted) {
        return Response.status(Response.Status.CREATED)
                .entity(before(periods.create(wanted)))
                .build();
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
