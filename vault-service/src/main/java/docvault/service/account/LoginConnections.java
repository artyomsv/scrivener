package docvault.service.account;

import io.quarkus.arc.Unremovable;
import io.quarkus.oidc.common.OidcRequestFilter;
import io.smallrye.mutiny.Uni;
import io.vertx.core.http.HttpHeaders;
import jakarta.inject.Singleton;

/**
 * Each request of Quarkus to Keycloak has its own connection (docs/spec/01, section 12). Quarkus
 * would keep a connection and use it again. If the other end closes it in the same moment, the
 * request gets no answer, and a person with the right password is not logged in. Quarkus has no
 * setting for this. LoginService does the same for its own question.
 */
@Singleton
@Unremovable
class LoginConnections implements OidcRequestFilter {

    @Override
    public Uni<Void> filter(OidcRequestFilterContext request) {
        // The client of Vert.x reads this header too, and does not keep the connection.
        request.request()
                .putHeader(HttpHeaders.CONNECTION.toString(), HttpHeaders.CLOSE.toString());
        return Uni.createFrom().voidItem();
    }
}
