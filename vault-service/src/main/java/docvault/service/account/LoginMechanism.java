package docvault.service.account;

import docvault.service.log.CodeField;
import docvault.service.log.IdField;
import docvault.service.log.LogEvent;
import docvault.service.log.SafeLog;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import docvault.service.web.ResponseHeaders;
import io.quarkus.oidc.runtime.OidcAuthenticationMechanism;
import io.quarkus.security.AuthenticationCompletionException;
import io.quarkus.security.AuthenticationRedirectException;
import io.quarkus.security.identity.IdentityProviderManager;
import io.quarkus.security.identity.SecurityIdentity;
import io.quarkus.security.identity.request.AuthenticationRequest;
import io.quarkus.vertx.http.runtime.security.ChallengeData;
import io.quarkus.vertx.http.runtime.security.HttpAuthenticationMechanism;
import io.quarkus.vertx.http.runtime.security.HttpCredentialTransport;
import io.smallrye.mutiny.Uni;
import io.vertx.ext.web.RoutingContext;
import jakarta.annotation.Priority;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Alternative;
import jakarta.inject.Inject;
import java.util.Set;

/**
 * The login of Quarkus with two changes. When Keycloak does not answer, the person is not logged
 * out: the answer is 503 and the cookie stays. It must be here, because Quarkus answers a failed
 * login with 401 before any later check sees it. ErrorMapper leads a page to the welcome page. It
 * also writes why a login ended without a login, because Quarkus says it only in a text.
 */
@Alternative
@Priority(1)
@ApplicationScoped
class LoginMechanism implements HttpAuthenticationMechanism {

    /** The only path from which Quarkus sends a browser to Keycloak. */
    private static final String LOGIN = "/api/auth/login";

    private static final String CALLBACK = "/api/auth/callback";

    private static final String LOGOUT = "/api/auth/logout";

    /** Keycloak adds it to the address of the callback. */
    private static final String STATE = "state";

    private final OidcAuthenticationMechanism quarkus;
    private final LoginService service;
    private final Logout logout;

    @Inject
    LoginMechanism(OidcAuthenticationMechanism quarkus, LoginService service, Logout logout) {
        this.quarkus = quarkus;
        this.service = service;
        this.logout = logout;
    }

    @Override
    public Uni<SecurityIdentity> authenticate(
            RoutingContext context, IdentityProviderManager identities) {
        return quarkus.authenticate(context, identities)
                .invoke(identity -> logWithoutState(context, identity))
                .onFailure()
                .recoverWithUni(failure -> explain(context, failure));
    }

    /** Quarkus answers a logout with a failure too. */
    private Uni<SecurityIdentity> explain(RoutingContext context, Throwable failure) {
        Uni<Void> before =
                isLogout(context) ? logout.untilSessionsHaveEnded() : Uni.createFrom().voidItem();
        return before.chain(() -> isKeycloakAway(context, failure))
                .invoke(away -> logRefusal(context, failure, away))
                .chain(away -> Uni.createFrom().failure(away ? withoutKeycloak(context) : failure));
    }

    /** The end of a good login is a failure too: a redirect without the code in the address. */
    private static void logRefusal(RoutingContext context, Throwable failure, boolean away) {
        if (!isCallback(context)
                || !(away || failure instanceof AuthenticationCompletionException)) {
            return;
        }
        Throwable cause = failure.getCause();
        log(context, away ? LoginRefusal.NO_ANSWER : LoginRefusal.of(cause), cause);
    }

    /** For Quarkus this is only somebody without a login. */
    private static void logWithoutState(RoutingContext context, SecurityIdentity identity) {
        if (identity == null && isCallback(context) && context.queryParams().contains(STATE)) {
            log(context, LoginRefusal.STATE_GONE, null);
        }
    }

    private static void log(RoutingContext context, LoginRefusal why, Throwable cause) {
        SafeLog.warn(
                LogEvent.LOGIN_REFUSED,
                cause,
                new IdField(IdField.Name.REQUEST_ID, ResponseHeaders.requestId(context)),
                new CodeField(CodeField.Name.FAILURE_CODE, why));
    }

    private Uni<Boolean> isKeycloakAway(RoutingContext context, Throwable failure) {
        if (LoginFault.gotNoAnswer(failure)) {
            service.gaveNoAnswer();
            return Uni.createFrom().item(true);
        }
        // Quarkus has ended the login on our side and now sends the browser to Keycloak.
        boolean isLogout = isLogout(context) && failure instanceof AuthenticationRedirectException;
        return isLogout || LoginFault.isUnclear(failure)
                ? service.isAway()
                : Uni.createFrom().item(false);
    }

    /** A logout always ends the login on our side, also when nobody can check the cookie. */
    private static Refusal withoutKeycloak(RoutingContext context) {
        if (isLogout(context)) {
            LoginCookies.delete(context);
        }
        return unavailable();
    }

    private static boolean isCallback(RoutingContext context) {
        return CALLBACK.equals(context.request().path());
    }

    private static boolean isLogout(RoutingContext context) {
        return LOGOUT.equals(context.request().path());
    }

    @Override
    public Uni<ChallengeData> getChallenge(RoutingContext context) {
        if (!LOGIN.equals(context.request().path())) {
            return quarkus.getChallenge(context);
        }
        // Else the browser shows a fault of its own at the address of Keycloak.
        return service.isAway()
                .chain(away ->
                        away
                                ? Uni.createFrom().failure(unavailable())
                                : quarkus.getChallenge(context));
    }

    private static Refusal unavailable() {
        return new Refusal(ErrorCode.LOGIN_SERVICE_UNAVAILABLE);
    }

    @Override
    public Set<Class<? extends AuthenticationRequest>> getCredentialTypes() {
        return quarkus.getCredentialTypes();
    }

    @Override
    public Uni<HttpCredentialTransport> getCredentialTransport(RoutingContext context) {
        return quarkus.getCredentialTransport(context);
    }

    /** Before the one of Quarkus, if both are asked. */
    @Override
    public int getPriority() {
        return quarkus.getPriority() + 1;
    }
}
