package docvault.service.account;

import docvault.service.session.VaultLock;
import docvault.service.web.ErrorCode;
import docvault.service.web.Needs;
import docvault.service.web.SpecialErrors;
import docvault.service.web.State;
import io.quarkus.oidc.OidcSession;
import io.quarkus.vertx.http.runtime.CurrentVertxRequest;
import io.smallrye.common.annotation.Blocking;
import io.smallrye.mutiny.Uni;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.Response;
import org.eclipse.microprofile.openapi.annotations.Operation;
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

    /** LoginPaths lets only this query through. Quarkus gives it to Keycloak. */
    private static final String FRESH = "prompt=login";

    private static final String FRESH_LOGIN = "/api/auth/login?" + FRESH;

    private final CurrentVertxRequest request;
    private final CurrentUser user;
    private final FreshLogins rule;
    private final LoginService service;
    private final OidcSession session;
    private final VaultLock lock;

    @Inject
    LoginResource(
            CurrentVertxRequest request,
            CurrentUser user,
            FreshLogins rule,
            LoginService service,
            OidcSession session,
            VaultLock lock) {
        this.request = request;
        this.user = user;
        this.rule = rule;
        this.service = service;
        this.session = session;
        this.lock = lock;
    }

    /**
     * Without a login, the second call of the same path goes to Keycloak. After it the browser
     * comes back to the callback and not to this path, so this cannot run in a circle.
     */
    @GET
    @Needs(State.A)
    @Path("/login")
    @Blocking
    @SpecialErrors(ErrorCode.ORIGIN_REFUSED)
    @Operation(operationId = "loginStart")
    @APIResponse(responseCode = "302", description = TO_ANOTHER_PAGE)
    public Uni<Response> login() {
        boolean wantsAFreshOne = FRESH.equals(request.getCurrent().request().query());
        boolean isOld = user.login().filter(login -> !rule.isFresh(login)).isPresent();
        if (!wantsAFreshOne || !isOld) {
            return Uni.createFrom().item(to(START_PAGE));
        }
        lock.lockAll(request.getCurrent());
        // Without Keycloak nobody can log in again, so the login stays.
        return service.isAway()
                .chain(away ->
                        away
                                ? Uni.createFrom().item(to(WELCOME_PAGE))
                                : session.logout().map(done -> to(FRESH_LOGIN)));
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
