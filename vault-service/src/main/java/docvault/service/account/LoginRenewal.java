package docvault.service.account;

import io.quarkus.oidc.OIDCException;
import io.quarkus.oidc.runtime.LogoutException;
import io.quarkus.security.AuthenticationException;
import io.quarkus.security.AuthenticationFailedException;

/**
 * Why Quarkus could not renew a login whose token has ended (docs/spec/01, section 12). Quarkus
 * reports each cause in the same way, as a person without a login.
 */
public final class LoginRenewal {

    /** Quarkus adds the old token under this name when it tried to renew the login. */
    private static final String OLD_TOKEN = "id_token";

    /** A field of each refusal of Keycloak (RFC 6749, section 5.2). */
    private static final String REFUSAL = "\"error\"";

    private LoginRenewal() {}

    /** Keycloak has not said no: it did not answer, or something in front of it did. */
    public static boolean gotNoAnswer(Throwable failure) {
        if (!(failure instanceof AuthenticationFailedException failed)
                || !failed.getAttributes().containsKey(OLD_TOKEN)) {
            return false;
        }
        return switch (failed.getCause()) {
            case null -> false;
            // Keycloak gave a new token, but it is not good.
            case AuthenticationException _ -> false;
            case LogoutException _ -> false;
            case OIDCException answer ->
                    answer.getMessage() == null || !answer.getMessage().contains(REFUSAL);
            // Not only an IOException: Quarkus loses the cause of some closed connections.
            default -> true;
        };
    }
}
