package docvault.service.account;

import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import io.quarkus.oidc.runtime.OidcAuthenticationMechanism;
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
 * The login of Quarkus with one change. When Keycloak does not answer, the person is not logged
 * out: the answer is 503 and the cookie stays. It must be here, because Quarkus answers a failed
 * login with 401 before any later check sees it. ErrorMapper leads a page to the welcome page.
 */
@Alternative
@Priority(1)
@ApplicationScoped
class LoginMechanism implements HttpAuthenticationMechanism {

    /** The only path from which Quarkus sends a browser to Keycloak. */
    private static final String LOGIN = "/api/auth/login";

    private final OidcAuthenticationMechanism quarkus;
    private final LoginService service;

    @Inject
    LoginMechanism(OidcAuthenticationMechanism quarkus, LoginService service) {
        this.quarkus = quarkus;
        this.service = service;
    }

    @Override
    public Uni<SecurityIdentity> authenticate(
            RoutingContext context, IdentityProviderManager identities) {
        return quarkus.authenticate(context, identities)
                .onFailure()
                .recoverWithUni(this::explain);
    }

    private Uni<SecurityIdentity> explain(Throwable failure) {
        if (LoginFault.gotNoAnswer(failure)) {
            return Uni.createFrom().failure(service.gaveNoAnswer());
        }
        if (LoginFault.isUnclear(failure)) {
            return service.isAway()
                    .chain(away -> Uni.createFrom().failure(away ? unavailable() : failure));
        }
        return Uni.createFrom().failure(failure);
    }

    @Override
    public Uni<ChallengeData> getChallenge(RoutingContext context) {
        if (!LOGIN.equals(context.request().path())) {
            return quarkus.getChallenge(context);
        }
        // Else the browser shows a fault of its own at the address of Keycloak.
        return service.isAway()
                .chain(
                        away ->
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
