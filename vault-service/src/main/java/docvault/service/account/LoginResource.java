package docvault.service.account;

import docvault.service.web.ErrorCode;
import docvault.service.web.LoginQuery;
import docvault.service.web.Needs;
import docvault.service.web.SpecialErrors;
import docvault.service.web.State;
import io.quarkus.oidc.OidcSession;
import io.quarkus.vertx.http.runtime.CurrentVertxRequest;
import io.smallrye.mutiny.Uni;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.Response;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.enums.ParameterIn;
import org.eclipse.microprofile.openapi.annotations.enums.SchemaType;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.parameters.Parameter;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;

/**
 * The end of a login (docs/spec/01, sections 12.1 and 12.2). A request comes here only with a
 * login: before that, Quarkus sends the browser to Keycloak. Each target is a fixed text, so no
 * request can change it.
 */
@Path("/api/auth")
public class LoginResource {

    private static final String TO_ANOTHER_PAGE = "The browser opens another page";

    private static final String START_PAGE = "/";
    private static final String WELCOME_PAGE = "/welcome";

    private static final String LOGIN = "/api/auth/login?";

    private final CurrentVertxRequest request;
    private final CurrentUser user;
    private final FreshLogins rule;
    private final LoginService service;
    private final OidcSession session;

    @Inject
    LoginResource(
            CurrentVertxRequest request,
            CurrentUser user,
            FreshLogins rule,
            LoginService service,
            OidcSession session) {
        this.request = request;
        this.user = user;
        this.rule = rule;
        this.service = service;
        this.session = session;
    }

    /**
     * Without a login, the second call of the same path goes to Keycloak. After it the browser
     * comes back to the callback and not to this path, so this cannot run in a circle.
     */
    @GET
    @Needs(State.A)
    @Path("/login")
    @SpecialErrors(ErrorCode.ORIGIN_REFUSED)
    @Operation(operationId = "loginStart")
    @Parameter(
            name = "prompt",
            in = ParameterIn.QUERY,
            schema = @Schema(type = SchemaType.STRING, enumeration = "login"))
    @Parameter(
            name = "ui_locales",
            in = ParameterIn.QUERY,
            schema =
                    @Schema(
                            type = SchemaType.STRING,
                            enumeration = {"de", "en"}))
    @APIResponse(responseCode = "302", description = TO_ANOTHER_PAGE)
    public Uni<Response> login() {
        // LoginPaths has refused each other query.
        LoginQuery query =
                LoginQuery.of(request.getCurrent().request().query()).orElse(LoginQuery.NONE);
        boolean isOld = user.login().filter(login -> !rule.isFresh(login)).isPresent();
        if (!query.wantsAFreshLogin() || !isOld) {
            return Uni.createFrom().item(to(START_PAGE));
        }
        // Without Keycloak nobody can log in again, so the login stays.
        return service.isAway()
                .chain(away ->
                        away
                                ? Uni.createFrom().item(to(WELCOME_PAGE))
                                : session.logout().map(done -> to(LOGIN + query.text())));
    }

    /** Quarkus has changed the code into tokens, or an old address was opened again. */
    @GET
    @Needs(State.A)
    @Path("/callback")
    @Operation(operationId = "loginCallback")
    @APIResponse(responseCode = "302", description = TO_ANOTHER_PAGE)
    public Response callback() {
        return to(START_PAGE);
    }

    private static Response to(String target) {
        return Response.status(Response.Status.FOUND).header(HttpHeaders.LOCATION, target).build();
    }
}
