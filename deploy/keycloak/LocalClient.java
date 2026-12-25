import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.cert.CertificateFactory;
import java.time.Duration;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;

/**
 * A small client of Keycloak for the local stack. It runs in the container of Keycloak, whose image
 * has no curl. Java starts this file as it is. It trusts only the local CA.
 *
 * <pre>
 * java LocalClient.java health        is green when the realm answers
 * java LocalClient.java create-user   reads the user as JSON from the standard input
 * </pre>
 *
 * It prints only the status of an answer that is not good, never a part of a user.
 */
public final class LocalClient {

    private static final String SERVER = System.getenv("KC_HOSTNAME");
    private static final Path SECRETS = Path.of("/run/secrets");
    private static final Duration LIMIT = Duration.ofSeconds(10);
    private static final Pattern TOKEN = Pattern.compile("\"access_token\"\\s*:\\s*\"([^\"]+)\"");

    private final HttpClient client;

    private LocalClient() throws IOException, GeneralSecurityException {
        client = HttpClient.newBuilder().sslContext(localCa()).connectTimeout(LIMIT).build();
    }

    public static void main(String[] words)
            throws IOException, InterruptedException, GeneralSecurityException {
        LocalClient keycloak = new LocalClient();
        int status =
                switch (words.length == 1 ? words[0] : "") {
                    case "health" -> keycloak.health();
                    case "create-user" -> keycloak.createUser(System.in.readAllBytes());
                    default -> throw new IllegalArgumentException("health or create-user");
                };
        if (status != 200 && status != 201) {
            System.err.println("Keycloak answers " + status);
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

    private int health() throws IOException, InterruptedException {
        return send(request("/realms/docvault")).statusCode();
    }

    private int createUser(byte[] user) throws IOException, InterruptedException {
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
        Matcher token = TOKEN.matcher(login.body());
        if (!token.find()) {
            return login.statusCode() == 200 ? 0 : login.statusCode();
        }
        return send(request("/admin/realms/docvault/users")
                        .header("Authorization", "Bearer " + token.group(1))
                        .header("Content-Type", "application/json")
                        .POST(BodyPublishers.ofByteArray(user)))
                .statusCode();
    }

    private static HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create(SERVER + path)).timeout(LIMIT);
    }

    private HttpResponse<String> send(HttpRequest.Builder request)
            throws IOException, InterruptedException {
        return client.send(request.build(), BodyHandlers.ofString());
    }
}
