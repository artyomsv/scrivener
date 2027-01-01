package docvault.service.account;

import io.quarkus.oidc.OIDCException;
import io.quarkus.security.AuthenticationException;
import java.util.Locale;

/** Why a login ended at the callback without a login (docs/spec/09, section 16.2). */
enum LoginRefusal {
    /**
     * Keycloak did not answer, or the connection ended before its answer. The browser goes to the
     * welcome page with the reason.
     */
    NO_ANSWER,

    /** Keycloak did not take the code. */
    CODE_REFUSED,

    /** Keycloak gave a token that is not good: its signature, its times or its nonce. */
    TOKEN_REFUSED,

    /** Keycloak sent back an error. Rarely, something is missing or is there twice. */
    CALLBACK_REFUSED,

    /**
     * This browser has no cookie for the state: the login took too long, the address is old, or the
     * state is of another browser. The name of the cookie holds the state.
     */
    STATE_GONE,

    /** For example a broken cookie. The line has the class of the cause. */
    OTHER;

    /** For a fault that is not a missing answer of Keycloak. */
    static LoginRefusal of(Throwable cause) {
        return switch (cause) {
            case null -> CALLBACK_REFUSED;
            case OIDCException _ -> CODE_REFUSED;
            case AuthenticationException _ -> TOKEN_REFUSED;
            default -> OTHER;
        };
    }

    @Override
    public String toString() {
        return name().toLowerCase(Locale.ROOT);
    }
}
