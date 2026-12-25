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
 * login with 401 before any later check sees it.
 */
@Alternative
@Priority(1)
@ApplicationScoped
class LoginMechanism implements HttpAuthenticationMechanism {

    private final OidcAuthenticationMechanism quarkus;

    @Inject
    LoginMechanism(OidcAuthenticationMechanism quarkus) {
        this.quarkus = quarkus;
    }

    @Override
    public Uni<SecurityIdentity> authenticate(
            RoutingContext context, IdentityProviderManager identities) {
        return quarkus.authenticate(context, identities)
                .onFailure(LoginRenewal::gotNoAnswer)
                .transform(failure -> new Refusal(ErrorCode.LOGIN_SERVICE_UNAVAILABLE));
    }

    @Override
    public Uni<ChallengeData> getChallenge(RoutingContext context) {
        return quarkus.getChallenge(context);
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
