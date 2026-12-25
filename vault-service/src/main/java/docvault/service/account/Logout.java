package docvault.service.account;

import static io.quarkus.oidc.SecurityEvent.SESSION_TOKENS_PROPERTY;

import io.quarkus.oidc.AuthorizationCodeTokens;
import io.quarkus.oidc.SecurityEvent;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.json.JsonObject;
import jakarta.enterprise.event.Event;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.Base64;
import org.eclipse.microprofile.jwt.JsonWebToken;

/**
 * The one place of the logout. Quarkus answers /api/auth/logout itself: it tells us first, then it
 * deletes the login cookie and sends the browser to Keycloak.
 */
@Singleton
class Logout {

    private static final String SID = "sid";

    private final Event<LoginEnded> ended;

    @Inject
    Logout(Event<LoginEnded> ended) {
        this.ended = ended;
    }

    void observe(@Observes SecurityEvent event) {
        switch (event.getEventType()) {
            case OIDC_LOGOUT_RP_INITIATED -> {
                JsonWebToken token = (JsonWebToken) event.getSecurityIdentity().getPrincipal();
                ended.fire(new LoginEnded(token.getSubject(), token.getClaim(SID)));
            }
            case OIDC_LOGOUT_RP_INITIATED_SESSION_EXPIRED -> {
                Object tokens = event.getEventProperties().get(SESSION_TOKENS_PROPERTY);
                ended.fire(ofExpired(((AuthorizationCodeTokens) tokens).getIdToken()));
            }
            default -> {
                // No logout of a person.
            }
        }
    }

    /**
     * The ID token is too old, but Quarkus has read it from its encrypted cookie and has checked
     * its signature.
     */
    static LoginEnded ofExpired(String token) {
        String middle = token.substring(token.indexOf('.') + 1, token.lastIndexOf('.'));
        byte[] claims = Base64.getUrlDecoder().decode(middle);
        JsonObject person = new JsonObject(Buffer.buffer(claims));
        return new LoginEnded(person.getString("sub"), person.getString(SID));
    }
}
