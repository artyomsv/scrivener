package docvault.service.deletion;

import docvault.service.deletion.LoginServer.Answer;
import io.quarkus.tls.TlsConfigurationRegistry;
import io.vertx.core.json.DecodeException;
import io.vertx.core.json.JsonObject;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HexFormat;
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

    private static final String CLIENT = "docvault-accounts";

    private static final String FORM =
            "grant_type=client_credentials&client_id=" + CLIENT + "&client_secret=";

    private static final HexFormat HEX = HexFormat.of().withUpperCase();

    /** The name in application.yml. It trusts only the CA of Keycloak. */
    private static final String TRUST = "login";

    private static final String REALMS = "/realms/";

    /** Another text could lead to another path. */
    private static final Pattern USER_ID =
            Pattern.compile("[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}");

    private static final Pattern TOKEN = Pattern.compile("[\\w.-]+");

    private static final int OKAY = 200;
    private static final int DELETED = 204;
    private static final int WRONG_FORM = 400;
    private static final int NO_LOGIN = 401;
    private static final int NOT_PERMITTED = 403;
    private static final int NOT_FOUND = 404;
    private static final int SERVER_FAULT = 500;

    private final String realm;
    private final Supplier<byte[]> secret;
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
        this.secret = secret;
        this.server = server;
    }

    static SSLContext trust(TlsConfigurationRegistry certificates) {
        try {
            javax.net.ssl.TrustManagerFactory factory =
                    javax.net.ssl.TrustManagerFactory.getInstance("PKIX");
            factory.init(certificates.get(TRUST).orElseThrow().getTrustStore());
            SSLContext context = SSLContext.getInstance("TLS");
            context.init(
                    null,
                    new javax.net.ssl.TrustManager[] {
                        new NoNames(
                                (javax.net.ssl.X509ExtendedTrustManager)
                                        factory.getTrustManagers()[0])
                    },
                    null);
            return context;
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
        String token = token();
        if (!isDeleted(task, token)) {
            checkRight(token);
            // The right can have come back after the first answer. Then the login is still there.
            isDeleted(task, token);
        }
    }

    /** False when Keycloak says that the login is not there, or that we may not delete it. */
    private boolean isDeleted(DeletionTask task, String token) {
        int status;
        try {
            status = server.send(request("/" + task.sub(), token).DELETE().build()).status();
        } catch (LoginDeletionException _) {
            return true;
        }
        return switch (status) {
            case DELETED -> true;
            case NOT_PERMITTED, NOT_FOUND -> false;
            default -> throw fault(status);
        };
    }

    /** The realm must know our secret. So another realm at this address cannot say "gone". */
    private String token() {
        byte[] own = secret.get();
        byte[] form = form(own);
        Arrays.fill(own, (byte) 0);
        HttpRequest request =
                HttpRequest.newBuilder(URI.create(realm + "/protocol/openid-connect/token"))
                        .header("Content-Type", "application/x-www-form-urlencoded")
                        .POST(BodyPublishers.ofByteArray(form))
                        .build();
        Answer answer;
        try {
            answer = server.send(request);
        } finally {
            Arrays.fill(form, (byte) 0);
        }
        return switch (answer.status()) {
            case OKAY -> tokenIn(answer.body());
            case WRONG_FORM, NO_LOGIN ->
                    throw new LoginDeletionException(LoginDeletionFault.CLIENT_REFUSED);
            default -> throw fault(answer.status());
        };
    }

    /** Each letter of the secret as its number, so none of them has a meaning in the form. */
    static byte[] form(byte[] secret) {
        byte[] start = FORM.getBytes(StandardCharsets.US_ASCII);
        ByteBuffer form = ByteBuffer.allocate(start.length + 3 * secret.length).put(start);
        for (byte letter : secret) {
            form.put((byte) '%')
                    .put((byte) HEX.toHighHexDigit(letter))
                    .put((byte) HEX.toLowHexDigit(letter));
        }
        return form.array();
    }

    private static String tokenIn(String body) {
        try {
            if (new JsonObject(body).getValue("access_token") instanceof String token
                    && TOKEN.matcher(token).matches()) {
                return token;
            }
        } catch (DecodeException _) {
            // The text of the exception can hold a part of the token.
        }
        throw new LoginDeletionException(LoginDeletionFault.OTHER);
    }

    /**
     * Keycloak says "not permitted" for a user who is gone and also for a missing right. With the
     * right, a new user without a name is only a wrong form. It makes no user. It proves only the
     * right of this moment, and not that the login is gone.
     */
    private void checkRight(String token) {
        HttpRequest request =
                request("", token)
                        .header("Content-Type", "application/json")
                        .POST(BodyPublishers.ofString("{}"))
                        .build();
        int status;
        try {
            status = server.send(request).status();
        } catch (LoginDeletionException _) {
            return;
        }
        switch (status) {
            case WRONG_FORM -> {}
            case NOT_PERMITTED ->
                    throw new LoginDeletionException(LoginDeletionFault.RIGHT_MISSING);
            default -> throw fault(status);
        }
    }

    /** The paths for the administration have another start, but the same server. */
    private HttpRequest.Builder request(String user, String token) {
        int place = realm.lastIndexOf(REALMS);
        if (place < 0) {
            throw new IllegalStateException("docvault.login.url names no realm");
        }
        String users = realm.substring(0, place) + "/admin" + realm.substring(place) + "/users";
        return HttpRequest.newBuilder(URI.create(users + user))
                .header("Authorization", "Bearer " + token);
    }

    private static LoginDeletionException fault(int status) {
        if (status == NO_LOGIN) {
            return new LoginDeletionException(LoginDeletionFault.TOKEN_REFUSED);
        }
        return new LoginDeletionException(
                status >= SERVER_FAULT ? LoginDeletionFault.UNREACHABLE : LoginDeletionFault.OTHER);
    }
}
