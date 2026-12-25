package docvault.service.web;

import docvault.service.account.Login;
import docvault.service.account.LoginRenewal;
import io.quarkus.oidc.JavaScriptRequestChecker;
import io.quarkus.security.identity.SecurityIdentity;
import io.quarkus.security.runtime.QuarkusSecurityIdentity;
import io.quarkus.vertx.http.runtime.security.ChallengeData;
import io.quarkus.vertx.http.runtime.security.HttpSecurityPolicy;
import io.smallrye.mutiny.Uni;
import io.vertx.ext.web.RoutingContext;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;

/**
 * Step 2 of the checks: each path that is not in OpenPaths needs a login (docs/spec/03, section 2).
 * Only the login path sends a browser to Keycloak. Each other path answers with a status, so a page
 * never gets a redirect in the place of data.
 */
@Singleton
class LoginCheck implements HttpSecurityPolicy, JavaScriptRequestChecker {

    private static final int SCRIPT_WITHOUT_LOGIN = 499;

    /** With this identity Quarkus asks for a login. Else a token without "sid" would be a 403. */
    private static final CheckResult NO_LOGIN =
            new CheckResult(false, QuarkusSecurityIdentity.builder().setAnonymous(true).build());

    private final OpenPaths open;

    @Inject
    LoginCheck(OpenPaths open) {
        this.open = open;
    }

    /**
     * An open path does not ask who it is, so a broken login cookie cannot close it. When Keycloak
     * does not answer, the person is not logged out: the cookie stays for the next request.
     */
    @Override
    public Uni<CheckResult> checkPermission(
            RoutingContext context,
            Uni<SecurityIdentity> identity,
            AuthorizationRequestContext request) {
        if (open.holds(context.request().path())) {
            return CheckResult.permit();
        }
        return identity.onFailure(LoginRenewal::gotNoAnswer)
                .transform(failure -> new Refusal(ErrorCode.LOGIN_SERVICE_UNAVAILABLE))
                .map(user -> Login.of(user).isEmpty() ? NO_LOGIN : CheckResult.PERMIT);
    }

    /** Quarkus asks this before it sends somebody to Keycloak. */
    @Override
    public boolean isJavaScriptRequest(RoutingContext context) {
        return isScript(context) || Route.of(context.request().path()) != Route.AUTH_LOGIN;
    }

    @Override
    public ChallengeData getChallenge(RoutingContext context) {
        int status = isScript(context) ? SCRIPT_WITHOUT_LOGIN : ErrorCode.LOGIN_REQUIRED.status();
        return new ChallengeData(status, "WWW-Authenticate", "OIDC");
    }

    private static boolean isScript(RoutingContext context) {
        return "JavaScript".equals(context.request().getHeader("X-Requested-With"));
    }
}
