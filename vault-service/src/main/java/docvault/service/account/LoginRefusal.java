package docvault.service.account;

import io.quarkus.oidc.OIDCException;
import io.quarkus.security.AuthenticationException;
import java.util.Locale;

/** Why a login ended at the callback without a login (docs/spec/09, section 16.2). */
enum LoginRefusal {
    /** Keycloak does not answer. The browser goes to the welcome page with the reason. */
    NO_ANSWER,

    /** The connection ended before the answer, but Keycloak answered the next question. */
    ANSWER_LOST,

    /** Keycloak did not take the code. */
    CODE_REFUSED,

    /** Keycloak gave a token that is not good: its signature, its times or its nonce. */
    TOKEN_REFUSED,

    /** The state is not the one of this browser, or Keycloak sent back an error. */
    CALLBACK_REFUSED,

    /** The cookie of the started login is gone: the login took too long, or the address is old. */
    STATE_GONE,

    /** For example a broken cookie. The line has the class of the cause. */
    OTHER;

    /** For a fault that is not a missing answer of Keycloak. */
    static LoginRefusal of(Throwable cause) {
        return switch (cause) {
            case null -> CALLBACK_REFUSED;
            case OIDCException _ -> CODE_REFUSED;
            case AuthenticationException _ -> TOKEN_REFUSED;
            // Quarkus asks a closed connection for its cause. It has none, and only this is left.
            case NullPointerException _ -> ANSWER_LOST;
            default -> OTHER;
        };
    }

    @Override
    public String toString() {
        return name().toLowerCase(Locale.ROOT);
    }
}
