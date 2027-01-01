package docvault.service.account;

import docvault.service.web.Refusal;
import io.quarkus.oidc.OIDCException;
import io.quarkus.oidc.runtime.LogoutException;
import io.quarkus.security.AuthenticationCompletionException;
import io.quarkus.security.AuthenticationException;
import io.quarkus.security.AuthenticationFailedException;
import java.io.IOException;

/**
 * Why Quarkus could not finish or renew a login (docs/spec/01, section 12). Quarkus reports each
 * cause in the same way, as a person without a login.
 */
final class LoginFault {

    /** Quarkus adds the old token under this name when it tried to renew the login. */
    private static final String OLD_TOKEN = "id_token";

    private LoginFault() {}

    /** Keycloak has not said no. LoginAnswers finds the answers that are not from Keycloak. */
    static boolean gotNoAnswer(Throwable failure) {
        return switch (failure) {
            case AuthenticationFailedException renewal ->
                    renewal.getAttributes().containsKey(OLD_TOKEN)
                            && !isOfKeycloak(renewal.getCause());
            // At the callback, the code was not changed into tokens.
            case AuthenticationCompletionException login ->
                    login.getCause() instanceof IOException
                            || login.getCause() instanceof Refusal;
            // Keycloak has not answered since the start.
            case OIDCException _ -> true;
            default -> false;
        };
    }

    /**
     * At the callback, a broken cookie and a fault that we do not know look the same. Only a
     * question to Keycloak shows if it is away.
     */
    static boolean isUnclear(Throwable failure) {
        return failure instanceof AuthenticationCompletionException login
                && !gotNoAnswer(login)
                && !isOfKeycloak(login.getCause());
    }

    private static boolean isOfKeycloak(Throwable cause) {
        return switch (cause) {
            case null -> true;
            // Keycloak gave a new token, but it is not good.
            case AuthenticationException _ -> true;
            case LogoutException _ -> true;
            case OIDCException _ -> true;
            default -> false;
        };
    }
}
