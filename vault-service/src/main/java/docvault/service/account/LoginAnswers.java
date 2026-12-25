package docvault.service.account;

import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import io.quarkus.arc.Unremovable;
import io.quarkus.oidc.common.OidcEndpoint;
import io.quarkus.oidc.common.OidcResponseFilter;
import io.smallrye.mutiny.Uni;
import jakarta.inject.Singleton;
import java.util.Set;

/**
 * Looks at each answer to a request for tokens. Keycloak gives them, or refuses with one of two
 * statuses (RFC 6749, section 5.2). Each other status is a fault, or comes from something in front
 * of a Keycloak that is away. For Quarkus all of them would be a refusal.
 */
@Singleton
@Unremovable
@OidcEndpoint(OidcEndpoint.Type.TOKEN)
class LoginAnswers implements OidcResponseFilter {

    private static final Set<Integer> OF_KEYCLOAK = Set.of(200, 400, 401);

    @Override
    public Uni<Void> filter(OidcResponseFilterContext answer) {
        return OF_KEYCLOAK.contains(answer.statusCode())
                ? Uni.createFrom().voidItem()
                : Uni.createFrom().failure(new Refusal(ErrorCode.LOGIN_SERVICE_UNAVAILABLE));
    }
}
