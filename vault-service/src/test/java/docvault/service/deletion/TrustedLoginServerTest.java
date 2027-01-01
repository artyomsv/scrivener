package docvault.service.deletion;

import static java.net.http.HttpResponse.BodyHandlers.discarding;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import com.sun.net.httpserver.HttpServer;
import docvault.arch.Covers;
import docvault.service.deletion.LoginServer.Answer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ProxySelector;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import javax.net.ssl.SSLContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** What the client refuses. KeycloakDeletedLoginTest has TLS and no connection. */
@Covers("FR-16")
class TrustedLoginServerTest {

    private static final int LARGEST = 64 * 1024;

    private final List<String> asked = new CopyOnWriteArrayList<>();
    private HttpServer server;

    @BeforeEach
    void start() throws IOException {
        server = local();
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

    /**
     * It would see when we ask, and could stop it. TLS hides the secret from it. The proxy is on in
     * the whole process, as with a system property.
     */
    @Test
    void aProxyOfTheProcessIsNotAsked() throws Exception {
        answer("/first", 200, "TEST");
        List<String> atTheProxy = new CopyOnWriteArrayList<>();
        HttpServer proxy = local();
        proxy.createContext(
                "/",
                exchange -> {
                    try (exchange) {
                        atTheProxy.add(exchange.getRequestURI().toString());
                        exchange.sendResponseHeaders(200, -1);
                    }
                });
        proxy.start();
        ProxySelector before = ProxySelector.getDefault();
        ProxySelector.setDefault(ProxySelector.of(proxy.getAddress()));
        try {
            String body = send("/first").body();
            assertEquals(List.of(), atTheProxy);
            assertEquals("TEST", body);

            HttpRequest request = HttpRequest.newBuilder(address("/first")).build();
            HttpClient.newHttpClient().send(request, discarding());
            assertEquals(1, atTheProxy.size(), "another client does ask it");
        } finally {
            ProxySelector.setDefault(before);
            proxy.stop(0);
        }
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

    /**
     * The value of the finished service (docs/spec/09, section 11.1). The next test has 1 second.
     */
    @Test
    void aQuestionHasTenSeconds() throws Exception {
        assertEquals(
                Duration.ofSeconds(10), new TrustedLoginServer(SSLContext.getDefault()).limit());
    }

    /** The start of the answer comes at once, and its end never does. */
    @Test
    void anAnswerWithoutAnEndIsNotWaitedFor() throws Exception {
        CountDownLatch end = new CountDownLatch(1);
        server.createContext(
                "/slow",
                exchange -> {
                    try (exchange) {
                        exchange.sendResponseHeaders(200, 2);
                        exchange.getResponseBody().write('T');
                        exchange.getResponseBody().flush();
                        end.await();
                    } catch (InterruptedException _) {
                        Thread.currentThread().interrupt();
                    }
                });
        TrustedLoginServer slow =
                new TrustedLoginServer(SSLContext.getDefault(), Duration.ofSeconds(1));
        HttpRequest request = HttpRequest.newBuilder(address("/slow")).build();
        try {
            LoginDeletionException refused =
                    assertTimeoutPreemptively(
                            Duration.ofSeconds(20),
                            () ->
                                    assertThrows(
                                            LoginDeletionException.class,
                                            () -> slow.send(request)));
            assertEquals(LoginDeletionFault.UNREACHABLE, refused.fault());
        } finally {
            end.countDown();
        }
    }

    private static HttpServer local() throws IOException {
        return HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    }

    private URI address(String path) {
        return URI.create("http://localhost:" + server.getAddress().getPort() + path);
    }

    private Answer send(String path) throws Exception {
        return new TrustedLoginServer(SSLContext.getDefault())
                .send(HttpRequest.newBuilder(address(path)).build());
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
