package docvault.service.deletion;

import io.quarkus.tls.TlsConfigurationRegistry;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.net.URI;
import java.net.http.HttpRequest;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import javax.net.ssl.SSLContext;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/**
 * Deletes the login of a person at Keycloak (docs/spec/09, section 11.1). It takes only a deletion
 * task of an account whose rows are gone. So no request can name the user.
 */
@Singleton
class LoginDeletion {

    /** The name in application.yml. It trusts only the CA of Keycloak. */
    private static final String TRUST = "login";

    private static final String REALMS = "/realms/";

    private static final String USERS = "/users/";

    /** Below it is the wait after wrong passwords. */
    private static final String WAITS = "/attack-detection/brute-force/users/";

    /** Another text could lead to another path. */
    private static final Pattern USER_ID =
            Pattern.compile("[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}");

    private static final int DELETED = 204;
    private static final int NOT_PERMITTED = 403;
    private static final int NOT_FOUND = 404;

    private final String realm;
    private final AccountsLogin accounts;
    private final LoginServer server;

    @Inject
    LoginDeletion(
            @ConfigProperty(name = "docvault.login.url") String realm,
            AccountsSecret secret,
            TlsConfigurationRegistry certificates) {
        this(realm, secret::bytes, new TrustedLoginServer(trust(certificates)));
    }

    LoginDeletion(String realm, Supplier<byte[]> secret, LoginServer server) {
        this.realm = realm;
        this.accounts = new AccountsLogin(realm, secret, server);
        this.server = server;
    }

    static SSLContext trust(TlsConfigurationRegistry certificates) {
        try {
            return certificates.get(TRUST).orElseThrow().createSSLContext();
        } catch (Exception e) {
            throw new IllegalStateException("Nobody can read the CA of Keycloak", e);
        }
    }

    /**
     * After it the login is gone, except in the open cases of docs/spec/09, section 11.1. It can
     * run twice.
     *
     * @throws LoginDeletionException when the login is perhaps still there
     */
    void delete(DeletionTask task) {
        if (task.target() != DeletionTarget.ACCOUNT || task.step() != DeletionStep.ROWS) {
            throw new IllegalStateException("the login goes only after all rows of an account");
        }
        if (!USER_ID.matcher(task.sub()).matches()) {
            throw new LoginDeletionException(LoginDeletionFault.USER_ID_REFUSED);
        }
        AccountsToken token = accounts.token();
        if (!isDeleted(task, token)) {
            checkRight(task, token);
            // The right can have come back after the first answer. Then the login is still there.
            isDeleted(task, token);
        }
    }

    /** False when Keycloak says that the login is not there, or that we may not delete it. */
    private boolean isDeleted(DeletionTask task, AccountsToken token) {
        int status = delete(USERS, task, token);
        return switch (status) {
            case DELETED -> true;
            case NOT_PERMITTED, NOT_FOUND -> false;
            default -> throw new LoginDeletionException(LoginDeletionFault.of(status));
        };
    }

    /**
     * Keycloak says "not permitted" for a user who is gone and also for a missing right. So this
     * ends the wait after wrong passwords of the same user. For a user who is gone, Keycloak looks
     * at the right for all users, else at the one for this user. It is a DELETE too, so what blocks
     * this method also blocks it. A good answer alone does not say that the login is gone.
     */
    private void checkRight(DeletionTask task, AccountsToken token) {
        int status = delete(WAITS, task, token);
        switch (status) {
            case DELETED -> {}
            case NOT_PERMITTED ->
                    throw new LoginDeletionException(LoginDeletionFault.RIGHT_MISSING);
            default -> throw new LoginDeletionException(LoginDeletionFault.of(status));
        }
    }

    /**
     * The paths for the administration have another start, but the same server.
     *
     * @param path ends before the ID of the user
     * @return the status of the answer
     */
    private int delete(String path, DeletionTask task, AccountsToken token) {
        int place = realm.lastIndexOf(REALMS);
        if (place < 0) {
            throw new IllegalStateException("docvault.login.url names no realm");
        }
        String admin = realm.substring(0, place) + "/admin" + realm.substring(place);
        HttpRequest request =
                HttpRequest.newBuilder(URI.create(admin + path + task.sub()))
                        .header("Authorization", "Bearer " + token.value())
                        .DELETE()
                        .build();
        return server.send(request).status();
    }
}
