package docvault.service.account;

import io.quarkus.security.identity.SecurityIdentity;
import java.time.Instant;
import java.util.Optional;
import org.eclipse.microprofile.jwt.Claims;
import org.eclipse.microprofile.jwt.JsonWebToken;

/**
 * What the checked ID token says about a login (docs/spec/01, section 12). Only "sub" names a
 * person. The name and the email are only shown, and we store neither.
 *
 * @param at when the person typed the password. A token without this time counts as very old, so it
 *     is never a fresh login
 * @param isRenewed whether the token did not come directly from a login. Keycloak gives the "nonce"
 *     of the login only to the first token, and Quarkus has compared it there
 */
// holds content
public record Login(
        String sub, String sid, Instant at, boolean isRenewed, String name, String email) {

    /** Empty for a token without "sub" or "sid". Nothing stands in for them. */
    public static Optional<Login> of(SecurityIdentity identity) {
        if (!(identity.getPrincipal() instanceof JsonWebToken token)) {
            return Optional.empty();
        }
        String sub = text(token, Claims.sub.name());
        String sid = text(token, "sid");
        if (sub == null || sid == null) {
            return Optional.empty();
        }
        return Optional.of(
                new Login(
                        sub,
                        sid,
                        time(token, Claims.auth_time.name()),
                        text(token, Claims.nonce.name()) == null,
                        text(token, "name"),
                        text(token, Claims.email.name())));
    }

    private static String text(JsonWebToken token, String claim) {
        Object value = token.getClaim(claim);
        return value instanceof String text && !text.isBlank() ? text : null;
    }

    private static Instant time(JsonWebToken token, String claim) {
        Object value = token.getClaim(claim);
        return value instanceof Long seconds ? Instant.ofEpochSecond(seconds) : Instant.EPOCH;
    }

    @Override
    public String toString() {
        return "Login";
    }
}
