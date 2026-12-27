package docvault.service.deletion;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.sun.net.httpserver.HttpServer;
import docvault.arch.Covers;
import docvault.service.deletion.LoginServer.Answer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpRequest;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import javax.net.ssl.SSLContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** What the client refuses. KeycloakDeletedLoginTest has TLS, the time limit and no connection. */
@Covers("FR-16")
class TrustedLoginServerTest {

    private static final int LARGEST = 64 * 1024;

    private final List<String> asked = new CopyOnWriteArrayList<>();
    private HttpServer server;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    /** Else somebody else gets the secret or the token. */
    @Test
    void aRedirectIsNotFollowed() throws Exception {
        answer("/first", 302, "");
        answer("/second", 200, "TEST");

        assertEquals(302, send("/first").status());
        assertEquals(List.of("/first"), asked);
    }

    @Test
    void aLargerAnswerIsRefused() throws Exception {
        answer("/good", 200, "T".repeat(LARGEST));
        answer("/large", 200, "T".repeat(LARGEST + 1));

        assertEquals(LARGEST, send("/good").body().length());
        LoginDeletionException refused =
                assertThrows(LoginDeletionException.class, () -> send("/large"));
        assertEquals(LoginDeletionFault.UNREACHABLE, refused.fault());
    }

    private Answer send(String path) throws Exception {
        URI address = URI.create("http://localhost:" + server.getAddress().getPort() + path);
        return new TrustedLoginServer(SSLContext.getDefault())
                .send(HttpRequest.newBuilder(address).build());
    }

    private void answer(String path, int status, String body) {
        server.createContext(
                path,
                exchange -> {
                    try (exchange) {
                        asked.add(exchange.getRequestURI().getPath());
                        byte[] bytes = body.getBytes(StandardCharsets.US_ASCII);
                        exchange.getResponseHeaders().set("Location", "/second");
                        exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
                        exchange.getResponseBody().write(bytes);
                    }
                });
    }
}
