package docvault.fakeai;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import javax.net.ssl.SSLContext;

/**
 * The fake AI provider. It listens on a free port of this computer, speaks only TLS and answers
 * POST {@value #PATH} from its script. Everything else is an error and never a friendly answer: 404
 * for another path or method, 401 for another key, and 501 when the script has no answer left.
 */
public final class FakeAi implements AutoCloseable {

    public static final String PATH = "/v1/chat/completions";

    private static final String AUTHORIZATION = "authorization";

    private final String key;
    private final Deque<ScriptedAnswer> open;
    private final List<SeenRequest> seen = new ArrayList<>();
    private final TestTls tls;
    private final HttpsServer server;
    private final ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor();
    private Totals totals = new Totals(0, 0, 0, 0);

    private FakeAi(Script script, String key, TestTls tls, HttpsServer server) {
        this.key = key;
        this.open = new ArrayDeque<>(script.answers());
        this.tls = tls;
        this.server = server;
    }

    /** Only a key with TEST- at its start is accepted, so nobody uses a real one here. */
    public static FakeAi start(Script script, String key) throws IOException {
        if (!key.startsWith("TEST-")) {
            throw new IllegalArgumentException("The key does not start with TEST-");
        }
        TestTls tls = TestTls.create();
        InetSocketAddress address = new InetSocketAddress(InetAddress.getLoopbackAddress(), 0);
        HttpsServer server = HttpsServer.create(address, 0);
        server.setHttpsConfigurator(new HttpsConfigurator(tls.server()));
        FakeAi fake = new FakeAi(script, key, tls, server);
        server.createContext("/", fake::handle);
        server.setExecutor(fake.threads);
        server.start();
        return fake;
    }

    /** The full address of chat completions. */
    public URI uri() {
        return URI.create("https://localhost:" + server.getAddress().getPort() + PATH);
    }

    /** The settings of a client that trusts only this server. */
    public SSLContext clientContext() {
        return tls.client();
    }

    /** All requests in the order of their arrival, also refused ones. */
    public synchronized List<SeenRequest> requests() {
        return List.copyOf(seen);
    }

    public synchronized Totals totals() {
        return totals;
    }

    /** Also ends an answer that still waits. */
    @Override
    public void close() {
        server.stop(0);
        threads.shutdownNow();
    }

    private void handle(HttpExchange exchange) throws IOException {
        try {
            String body =
                    new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            boolean rightKey =
                    List.of("Bearer " + key)
                            .equals(exchange.getRequestHeaders().get(AUTHORIZATION));
            SeenRequest request =
                    new SeenRequest(
                            exchange.getRequestMethod(),
                            exchange.getRequestURI().toString(),
                            headers(exchange, rightKey),
                            body);
            send(exchange, replyTo(request, rightKey));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            exchange.close();
        }
    }

    private Reply replyTo(SeenRequest request, boolean rightKey) throws InterruptedException {
        remember(request);
        if (!request.isChatCompletion(PATH)) {
            return Reply.error(404, "TEST-unknown path or method");
        }
        if (!rightKey) {
            return Reply.error(401, "TEST-wrong key");
        }
        ScriptedAnswer answer = nextAnswer();
        if (answer == null) {
            return Reply.error(501, "TEST-the script has no answer left");
        }
        Thread.sleep(answer.delay());
        return Reply.of(answer, key);
    }

    private synchronized void remember(SeenRequest request) {
        seen.add(request);
        totals =
                new Totals(
                        totals.requests() + 1,
                        totals.answers(),
                        totals.inputTokens(),
                        totals.outputTokens());
    }

    private synchronized ScriptedAnswer nextAnswer() {
        ScriptedAnswer answer = open.poll();
        if (answer != null) {
            totals =
                    new Totals(
                            totals.requests(),
                            totals.answers() + 1,
                            totals.inputTokens() + answer.inputTokens(),
                            totals.outputTokens() + answer.outputTokens());
        }
        return answer;
    }

    private static Map<String, List<String>> headers(HttpExchange exchange, boolean rightKey) {
        Map<String, List<String>> headers = new TreeMap<>();
        exchange.getRequestHeaders()
                .forEach((name, values) ->
                        headers.put(name.toLowerCase(Locale.ROOT), List.copyOf(values)));
        if (!rightKey) {
            headers.computeIfPresent(AUTHORIZATION, (name, values) -> List.of("not the TEST- key"));
        }
        return Map.copyOf(headers);
    }

    private static void send(HttpExchange exchange, Reply reply) throws IOException {
        byte[] body = reply.body().getBytes(StandardCharsets.UTF_8);
        reply.headers().forEach(exchange.getResponseHeaders()::set);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        if (body.length == 0) {
            exchange.sendResponseHeaders(reply.status(), -1);
            return;
        }
        exchange.sendResponseHeaders(reply.status(), body.length);
        exchange.getResponseBody().write(body);
    }
}
