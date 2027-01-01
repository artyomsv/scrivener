package docvault.service.job;

import docvault.service.log.LogLines;
import docvault.service.ops.TestCertificate;
import docvault.service.web.RequestLog;
import io.quarkus.tls.TlsConfigurationRegistry;
import io.vertx.core.Vertx;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.Socket;
import java.net.SocketException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublisher;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import javax.net.ssl.SSLException;
import org.eclipse.microprofile.config.ConfigProvider;

/**
 * A second internal server with handlers of a test, because the product refuses each caller today.
 * It uses the Vert.x instance, the certificate and the options of the product.
 */
@Singleton
class TestServer {

    static final CallerCheck EACH_CALLER = call -> {};

    private final Vertx vertx;
    private final TlsConfigurationRegistry certificates;
    private final RequestLog log;
    private HttpClient client;
    private InternalServer server;

    @Inject
    TestServer(Vertx vertx, TlsConfigurationRegistry certificates, RequestLog log) {
        this.vertx = vertx;
        this.certificates = certificates;
        this.log = log;
    }

    /** With the same handler for each route. */
    void start(CallerCheck check, InternalHandler handler) {
        start(
                check,
                Arrays.stream(InternalRoute.values())
                        .collect(Collectors.toMap(Function.identity(), route -> handler)));
    }

    void start(CallerCheck check, Map<InternalRoute, InternalHandler> handlers) {
        start(
                new InternalServer.Parts(
                        vertx, InternalListener.options(certificates, 0), log, check, handlers));
    }

    /** With another Vert.x, and the same handler for the output. */
    void start(Vertx other, CallerCheck check, InternalHandler handler) {
        start(
                new InternalServer.Parts(
                        other,
                        InternalListener.options(certificates, 0),
                        log,
                        check,
                        Map.of(InternalRoute.OUTPUT, handler)));
    }

    /** Another time limit for a silent sender. */
    void start(Duration maxSilence, InternalHandler handler) {
        start(
                new InternalServer.Parts(
                        vertx,
                        InternalListener.options(certificates, 0),
                        log,
                        EACH_CALLER,
                        Map.of(InternalRoute.KEY, handler),
                        maxSilence));
    }

    private void start(InternalServer.Parts parts) {
        client =
                TestCertificate.clientFor(
                        Path.of(
                                ConfigProvider.getConfig()
                                        .getValue("docvault.tls.certificate", String.class)));
        server = InternalServer.start(parts);
    }

    void stop() {
        client.shutdownNow();
        server.close();
    }

    HttpClient client() {
        return client;
    }

    HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create("https://localhost:" + server.port() + path));
    }

    /** The route with the largest body. */
    HttpRequest output(BodyPublisher body) {
        return request("/job/v1/outputs/1").PUT(body).build();
    }

    HttpResponse<String> send(HttpRequest request) throws IOException, InterruptedException {
        return LogLines.answered(client.send(request, HttpResponse.BodyHandlers.ofString()));
    }

    /** For a place that permits no checked exception. */
    HttpResponse<String> sendAndWait(HttpRequest request) {
        return LogLines.answered(
                client.sendAsync(request, HttpResponse.BodyHandlers.ofString()).join());
    }

    static void answer(InternalCall call) {
        call.context().response().setStatusCode(204).end();
    }

    Socket connect() throws IOException {
        Socket socket =
                client.sslContext().getSocketFactory().createSocket("localhost", server.port());
        // Longer than the service waits for a silent sender.
        socket.setSoTimeout(45_000);
        return socket;
    }

    /** To the route of the key. The header tells the length of the body. */
    static void send(Socket socket, String header, String body) throws IOException {
        String head = "POST /job/v1/key HTTP/1.1\r\nHost: localhost\r\n" + header + "\r\n\r\n";
        OutputStream output = socket.getOutputStream();
        output.write((head + body).getBytes(StandardCharsets.UTF_8));
        output.flush();
    }

    /** Reads up to the end of the connection, so the service must close it. */
    String answerTo(String header, String body) throws IOException {
        try (Socket socket = connect()) {
            send(socket, header, body);
            ByteArrayOutputStream answer = new ByteArrayOutputStream();
            try {
                socket.getInputStream().transferTo(answer);
            } catch (SocketException | SSLException e) {
                // The service cuts a connection with an unread rest.
            }
            return answer.toString(StandardCharsets.UTF_8);
        }
    }
}
