package docvault.service.account;

import docvault.service.web.ErrorCode;
import docvault.service.web.Idempotent;
import docvault.service.web.Needs;
import docvault.service.web.NeedsLoginMark;
import docvault.service.web.SpecialErrors;
import docvault.service.web.State;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.core.MediaType;
import org.eclipse.microprofile.openapi.annotations.Operation;

/** One REST method for each state that needs a login. The answer stands for data of a person. */
@Path("/api/test-needs")
public class NeedsProbe {

    static final String DATA = "CANARY-data";

    private final CurrentUser user;

    @Inject
    NeedsProbe(CurrentUser user) {
        this.user = user;
    }

    /** The check before it must leave the login for the resource. */
    @GET
    @Needs(State.L)
    @Path("/login")
    public String login() {
        return user.requireSub().isEmpty() ? "TEST-nobody" : DATA;
    }

    /** Only the login that the header names gets the answer. */
    @GET
    @Needs(State.L)
    @NeedsLoginMark
    @Operation(operationId = "testLoginMark")
    @Path("/login-mark")
    public String loginMark() {
        return DATA;
    }

    @GET
    @Needs(State.S)
    @Path("/vault")
    public String vault() {
        return DATA;
    }

    /** With each annotation that the OpenAPI file shows. ApiFileTest reads them there. */
    @GET
    @Needs(State.V)
    @Idempotent
    @SpecialErrors({ErrorCode.STATE_CONFLICT, ErrorCode.NOT_FOUND})
    @Operation(operationId = "testOpen")
    @Path("/open")
    public String open() {
        return DATA;
    }

    @POST
    @Needs(State.V)
    @Consumes(MediaType.APPLICATION_JSON)
    @Path("/open")
    public String open(Body body) {
        return DATA;
    }

    /** Next to it, "/parts/open" needs more. */
    @GET
    @Needs(State.L)
    @Path("/parts/{part}")
    public String part() {
        return DATA;
    }

    @GET
    @Needs(State.V)
    @Path("/parts/open")
    public String openPart() {
        return DATA;
    }

    @GET
    @Needs(State.CE)
    @Path("/editor")
    public String editor() {
        return DATA;
    }

    @POST
    @Needs(State.OP)
    @Consumes(MediaType.APPLICATION_JSON)
    @Path("/operator")
    public String operator(Body body) {
        return "TEST-name".equals(body.name()) ? DATA : "TEST-other-body";
    }

    public record Body(String name) {}
}
