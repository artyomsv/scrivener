package docvault.service.account;

import docvault.service.web.Needs;
import docvault.service.web.State;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.Response;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;

/**
 * The end of a login (docs/spec/01, section 12.1). A request comes here only with a login: before
 * that, Quarkus sends the browser to Keycloak. The browser then always goes to the start page. The
 * target is a fixed text, so no request can change it.
 */
@Path("/api/auth")
public class LoginResource {

    private static final String TO_ANOTHER_PAGE = "The browser opens another page";

    @GET
    @Needs(State.A)
    @Path("/login")
    @Operation(operationId = "loginStart")
    @APIResponse(responseCode = "302", description = TO_ANOTHER_PAGE)
    public Response login() {
        return toTheStartPage();
    }

    /** Quarkus has changed the code into tokens, or an old address was opened again. */
    @GET
    @Needs(State.A)
    @Path("/callback")
    @Operation(operationId = "loginCallback")
    @APIResponse(responseCode = "302", description = TO_ANOTHER_PAGE)
    public Response callback() {
        return toTheStartPage();
    }

    private static Response toTheStartPage() {
        return Response.status(Response.Status.FOUND).header(HttpHeaders.LOCATION, "/").build();
    }
}
