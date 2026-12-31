package docvault.service.account;

import io.quarkus.security.identity.SecurityIdentity;
import java.time.Duration;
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
 * @param byPassword whether the person typed the password for exactly this token. Only the first
 *     token of a login has a "nonce", and Quarkus has compared it. The "acr" is 0 when the cookie
 *     of Keycloak was enough for this login
 */
// holds content
public record Login(
        String sub, String sid, Instant at, boolean byPassword, String name, String email) {

    /** The level of a login with the password. Our login flow then wants the second factor too. */
    private static final String PASSWORD = "1";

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
                        isByPassword(token),
                        text(token, "name"),
                        text(token, Claims.email.name())));
    }

    /**
     * No session of the vault lasts longer (docs/spec/01, section 10.3). Keycloak can end the login
     * before this time, for example at a logout.
     *
     * @param longest docvault.session.login-max
     */
    public Instant endsAt(Duration longest) {
        return at.plus(longest);
    }

    private static boolean isByPassword(JsonWebToken token) {
        return text(token, Claims.nonce.name()) != null
                && PASSWORD.equals(text(token, Claims.acr.name()));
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
