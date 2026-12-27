import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.cert.CertificateFactory;
import java.time.Duration;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;

/**
 * A small client of Keycloak for the local stack. It runs in the container of Keycloak, whose image
 * has no curl. Java starts this file as it is. It trusts only the local CA.
 *
 * <pre>
 * java LocalClient.java health              is green when the realm answers
 * java LocalClient.java create-user BYTES   reads the user as JSON from the standard input
 * java LocalClient.java give-scope          for a realm that an older Keycloak made (runbook R10)
 * </pre>
 *
 * BYTES is the length of the input. When fewer bytes arrive, Keycloak gets no request. Of an answer
 * that is not good, it prints which request got it, the status and the key of the error, never a
 * part of a user.
 */
public final class LocalClient {

    private static final String SERVER = System.getenv("KC_HOSTNAME");
    private static final Path SECRETS = Path.of("/run/secrets");
    private static final Duration LIMIT = Duration.ofSeconds(10);
    private static final Pattern TOKEN = Pattern.compile("\"access_token\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern ACCOUNTS = idBefore("clientId", "docvault-accounts");
    private static final Pattern SCOPE = idBefore("name", "kc-admin-api");
    private static final Pattern ERROR_KEY =
            Pattern.compile("\"error(?:Message)?\"\\s*:\\s*\"([A-Za-z_-]{1,64})\"");

    private final HttpClient client;
    private String token = "";

    private LocalClient() throws IOException, GeneralSecurityException {
        client = HttpClient.newBuilder().sslContext(localCa()).connectTimeout(LIMIT).build();
    }

    public static void main(String[] words)
            throws IOException, InterruptedException, GeneralSecurityException {
        LocalClient keycloak = new LocalClient();
        String problem =
                switch (words.length == 0 ? "" : words[0]) {
                    case "health" -> keycloak.health();
                    case "create-user" ->
                            keycloak.createUser(
                                    System.in.readAllBytes(), Integer.parseInt(words[1]));
                    case "give-scope" -> keycloak.giveScope();
                    default ->
                            throw new IllegalArgumentException(
                                    "health, create-user BYTES or give-scope");
                };
        if (!problem.isEmpty()) {
            System.err.println(problem);
            System.exit(1);
        }
    }

    private static SSLContext localCa() throws IOException, GeneralSecurityException {
        KeyStore trusted = KeyStore.getInstance("PKCS12");
        trusted.load(null, null);
        try (InputStream ca = Files.newInputStream(SECRETS.resolve("tls_ca"))) {
            trusted.setCertificateEntry(
                    "ca", CertificateFactory.getInstance("X.509").generateCertificate(ca));
        }
        TrustManagerFactory trust =
                TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        trust.init(trusted);
        SSLContext context = SSLContext.getInstance("TLSv1.3");
        context.init(null, trust.getTrustManagers(), null);
        return context;
    }

    private String health() throws IOException, InterruptedException {
        return problem("realm", 200, send(request("/realms/docvault")), "");
    }

    private String createUser(byte[] user, int expected) throws IOException, InterruptedException {
        if (user.length != expected) {
            return "Only " + user.length + " of " + expected + " bytes of the user arrived";
        }
        String problem = logIn();
        if (!problem.isEmpty()) {
            return problem;
        }
        HttpResponse<String> made =
                send(
                        admin("/users")
                                .header("Content-Type", "application/json")
                                .POST(BodyPublishers.ofByteArray(user)));
        return problem("user", 201, made, new String(user, StandardCharsets.UTF_8));
    }

    /** Keycloak writes the ID of an object directly before its name. */
    private static Pattern idBefore(String key, String name) {
        return Pattern.compile("\"id\":\"([^\"]+)\",\"" + key + "\":\"" + name + "\"");
    }

    /** Keycloak makes the scope in each realm, but gives it only to its own clients. */
    private String giveScope() throws IOException, InterruptedException {
        String problem = logIn();
        if (!problem.isEmpty()) {
            return problem;
        }
        HttpResponse<String> clients = send(admin("/clients?clientId=docvault-accounts"));
        HttpResponse<String> scopes = send(admin("/client-scopes"));
        Matcher accounts = ACCOUNTS.matcher(clients.body());
        Matcher scope = SCOPE.matcher(scopes.body());
        if (!accounts.find()) {
            return problem("client docvault-accounts", 0, clients, "");
        }
        if (!scope.find()) {
            return problem("scope kc-admin-api", 0, scopes, "");
        }
        String path =
                "/clients/" + accounts.group(1) + "/default-client-scopes/" + scope.group(1);
        return problem("new scope", 204, send(admin(path).PUT(BodyPublishers.noBody())), "");
    }

    /** Keeps the token of the first account of Keycloak. Empty, or the problem. */
    private String logIn() throws IOException, InterruptedException {
        String secret = Files.readString(SECRETS.resolve("keycloak_admin"));
        HttpResponse<String> login =
                send(
                        request("/realms/master/protocol/openid-connect/token")
                                .header("Content-Type", "application/x-www-form-urlencoded")
                                .POST(
                                        BodyPublishers.ofString(
                                                "grant_type=client_credentials"
                                                        + "&client_id=docvault-setup"
                                                        + "&client_secret="
                                                        + secret)));
        Matcher found = TOKEN.matcher(login.body());
        if (login.statusCode() != 200 || !found.find()) {
            return problem("token", 0, login, secret);
        }
        token = found.group(1);
        return "";
    }

    private HttpRequest.Builder admin(String path) {
        return request("/admin/realms/docvault" + path).header("Authorization", "Bearer " + token);
    }

    /** Empty for the good status. A key that is also in the sent text could be a part of a user. */
    private static String problem(
            String request, int good, HttpResponse<String> answer, String sent) {
        if (answer.statusCode() == good) {
            return "";
        }
        Matcher key = ERROR_KEY.matcher(answer.body());
        boolean safe =
                key.find()
                        && !sent.toLowerCase(Locale.ROOT)
                                .contains(key.group(1).toLowerCase(Locale.ROOT));
        return "Request for the "
                + request
                + ": Keycloak answers "
                + answer.statusCode()
                + (safe ? " " + key.group(1) : "");
    }

    private static HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create(SERVER + path)).timeout(LIMIT);
    }

    private HttpResponse<String> send(HttpRequest.Builder request)
            throws IOException, InterruptedException {
        return client.send(request.build(), BodyHandlers.ofString());
    }
}
