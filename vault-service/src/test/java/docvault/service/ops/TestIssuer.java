package docvault.service.ops;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.Instant;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.net.ssl.SSLContext;

/**
 * Stands for Keycloak in the tests of this module. It signs what the code of a test says, see
 * {@link TestTokenKey#code}, and refuses each other code. The service has no other way in than in
 * production: it checks the signature, the issuer and the times of each token. The password and the
 * second factor are the job of the real Keycloak, at which the module stack-tests logs in.
 */
final class TestIssuer {

    private static final String REALM = "/realms/TEST-realm";

    private static final Pattern CODE =
            Pattern.compile("(?:^|&)code=TEST-([\\w-]+)\\.([\\w-]+)(?:&|$)");

    private final HttpsServer server;
    private final TestTokenKey key = new TestTokenKey();

    private TestIssuer(HttpsServer server) {
        this.server = server;
    }

    static TestIssuer start(SSLContext context) throws IOException {
        HttpsServer server =
                HttpsServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.setHttpsConfigurator(new HttpsConfigurator(context));
        TestIssuer issuer = new TestIssuer(server);
        server.createContext(
                REALM + "/.well-known/openid-configuration",
                exchange -> answer(exchange, 200, issuer.document()));
        server.createContext(
                REALM + "/certs", exchange -> answer(exchange, 200, issuer.key.publicKeys()));
        server.createContext(REALM + "/token", issuer::giveTokens);
        server.start();
        return issuer;
    }

    String url() {
        return "https://localhost:" + server.getAddress().getPort() + REALM;
    }

    void stop() {
        server.stop(0);
    }

    private void giveTokens(HttpExchange exchange) throws IOException {
        String request =
                new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        Matcher code = CODE.matcher(request);
        if (!code.find()) {
            answer(exchange, 400, "{\"error\": \"invalid_grant\"}");
            return;
        }
        String claims = TestTokenKey.decode(code.group(1));
        if (claims.contains("TEST-try")) {
            System.setProperty("trial.port", "" + exchange.getRemoteAddress().getPort());
        }
        if (claims.contains("TEST-cut")) {
            exchange.close();
            return;
        }
        if (claims.contains("TEST-slow")) {
            try {
                Thread.sleep(6_000);
            } catch (InterruptedException e) {
                throw new IOException(e);
            }
        }
        String tokens =
                """
                {"token_type": "Bearer", "expires_in": 300, "id_token": "%s", "access_token": "%s"}
                """
                        .formatted(token(code.group(1)), token(code.group(2)));
        answer(exchange, 200, tokens);
    }

    private String token(String claims) {
        long now = Instant.now().getEpochSecond();
        String fixed =
                "\"iss\": \"%s\", \"aud\": \"docvault-web\", \"iat\": %d, \"exp\": %d"
                        .formatted(url(), now, now + 300);
        try {
            return key.sign("{" + fixed + ", " + TestTokenKey.decode(claims) + "}");
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("No test token", e);
        }
    }

    /**
     * Written by hand: this class runs before Quarkus, and the JSON of Vert.x would then belong to
     * the wrong class loader for the rest of the tests.
     */
    private String document() {
        String document =
                """
                {
                  "issuer": "ISSUER",
                  "authorization_endpoint": "ISSUER/auth",
                  "token_endpoint": "ISSUER/token",
                  "jwks_uri": "ISSUER/certs",
                  "end_session_endpoint": "ISSUER/logout"
                }
                """;
        return document.replace("ISSUER", url());
    }

    private static void answer(HttpExchange exchange, int status, String body) throws IOException {
        try (exchange) {
            exchange.getRequestBody().readAllBytes();
            byte[] content = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, content.length);
            exchange.getResponseBody().write(content);
        }
    }
}
