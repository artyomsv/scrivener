package docvault.service.account;

import static io.quarkus.oidc.SecurityEvent.SESSION_TOKENS_PROPERTY;

import io.quarkus.oidc.AuthorizationCodeTokens;
import io.quarkus.oidc.SecurityEvent;
import io.smallrye.mutiny.Uni;
import io.vertx.core.Context;
import io.vertx.core.Vertx;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.json.JsonObject;
import jakarta.enterprise.event.Event;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.time.Duration;
import java.util.Base64;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import org.eclipse.microprofile.jwt.JsonWebToken;

/**
 * The one place of the logout. Quarkus answers /api/auth/logout itself: it tells us first, then it
 * deletes the login cookie and sends the browser to Keycloak.
 */
@Singleton
class Logout {

    private static final String SID = "sid";

    /** So long a logout waits for the end of the vault sessions (L04). */
    static final Duration LIMIT = Duration.ofSeconds(5);

    private final Event<LoginEnded> ended;
    private final Vertx vertx;

    /** The logouts whose vault sessions still end. */
    private final Map<UUID, CompletableFuture<Void>> running = new ConcurrentHashMap<>();

    @Inject
    Logout(Event<LoginEnded> ended, Vertx vertx) {
        this.ended = ended;
        this.vertx = vertx;
    }

    void observe(@Observes SecurityEvent event) {
        switch (event.getEventType()) {
            case OIDC_LOGOUT_RP_INITIATED -> {
                JsonWebToken token = (JsonWebToken) event.getSecurityIdentity().getPrincipal();
                tell(new LoginEnded(token.getSubject(), token.getClaim(SID)));
            }
            case OIDC_LOGOUT_RP_INITIATED_SESSION_EXPIRED -> {
                Object tokens = event.getEventProperties().get(SESSION_TOKENS_PROPERTY);
                tell(ofExpired(((AuthorizationCodeTokens) tokens).getIdToken()));
            }
            default -> {
                // No logout of a person.
            }
        }
    }

    /** This thread must not wait, and the end of a session needs the database. */
    private void tell(LoginEnded login) {
        UUID key = UUID.randomUUID();
        CompletableFuture<Void> done = new CompletableFuture<>();
        running.put(key, done.completeOnTimeout(null, LIMIT.toSeconds(), TimeUnit.SECONDS));
        ended.fireAsync(login)
                .whenComplete((event, fault) -> {
                    running.remove(key);
                    done.complete(null);
                });
    }

    /**
     * Waits until the vault sessions of each logout so far have ended. Quarkus tells about a logout
     * before it answers, so the one of the caller is among them.
     */
    Uni<Void> untilSessionsHaveEnded() {
        CompletableFuture<?>[] now = running.values().toArray(CompletableFuture<?>[]::new);
        // The end comes on another thread, and each request keeps its own.
        Context caller = vertx.getOrCreateContext();
        return Uni.createFrom()
                .completionStage(() -> CompletableFuture.allOf(now))
                .emitOn(step -> caller.runOnContext(_ -> step.run()));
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
