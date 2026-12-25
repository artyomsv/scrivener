package docvault.service.ops;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import javax.net.ssl.SSLContext;

/**
 * Stands for Keycloak in the tests of this module. It has the document that the service reads at
 * its start, but no key, and it refuses each code. So nobody can log in here: a login without a
 * second factor does not exist, also not in a test. The module stack-tests logs in at the real
 * Keycloak.
 */
final class TestIssuer {

    private static final String REALM = "/realms/TEST-realm";

    private final HttpsServer server;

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
        server.createContext(REALM + "/certs", exchange -> answer(exchange, 200, "{\"keys\": []}"));
        server.createContext(
                REALM + "/token",
                exchange -> answer(exchange, 400, "{\"error\": \"invalid_grant\"}"));
        server.start();
        return issuer;
    }

    String url() {
        return "https://localhost:" + server.getAddress().getPort() + REALM;
    }

    void stop() {
        server.stop(0);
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
