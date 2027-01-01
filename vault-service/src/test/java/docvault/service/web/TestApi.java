package docvault.service.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import docvault.service.log.LogLines;
import docvault.service.ops.TestCertificate;
import io.vertx.core.json.JsonObject;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.Socket;
import java.net.SocketException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Set;
import java.util.UUID;
import javax.net.ssl.SSLException;
import org.eclipse.microprofile.config.ConfigProvider;

/** Calls the running service as a browser does. */
public final class TestApi {

    static final int PORT = 8443;

    static final String ORIGIN = "https://localhost:" + PORT;

    /** The milliseconds until a missing answer is a fault. */
    static final int WAIT = 20_000;

    private static final Set<String> CHANGING = Set.of("POST", "PUT", "PATCH", "DELETE");

    private final HttpClient client =
            TestCertificate.clientFor(
                    Path.of(
                            ConfigProvider.getConfig()
                                    .getValue("docvault.tls.certificate", String.class)));

    HttpClient client() {
        return client;
    }

    HttpResponse<String> get(String path) throws IOException, InterruptedException {
        return send(request("GET", path, ""));
    }

    HttpResponse<String> post(String path, String json) throws IOException, InterruptedException {
        return send(request("POST", path, json).header("Content-Type", "application/json"));
    }

    /** With the headers that our page sends with a change. */
    HttpRequest.Builder request(String method, String path, String body) {
        HttpRequest.Builder request = plainRequest(method, path, body);
        return CHANGING.contains(method)
                ? request.headers("X-Docvault-Request", "1", "Origin", ORIGIN)
                : request;
    }

    HttpRequest.Builder plainRequest(String method, String path, String body) {
        return HttpRequest.newBuilder(URI.create(ORIGIN + path))
                .method(
                        method,
                        body.isEmpty() ? BodyPublishers.noBody() : BodyPublishers.ofString(body));
    }

    HttpResponse<String> send(HttpRequest.Builder request)
            throws IOException, InterruptedException {
        return LogLines.answered(
                client.send(request.build(), HttpResponse.BodyHandlers.ofString()));
    }

    /** For a request that the client of Java cannot send. */
    Socket open() throws IOException {
        Socket socket = client.sslContext().getSocketFactory().createSocket("localhost", PORT);
        socket.setSoTimeout(WAIT);
        return socket;
    }

    /** The start of a POST. Each header is a whole line. */
    static String head(String path, String... headers) {
        return "POST %s HTTP/1.1\r\nHost: localhost:%d\r\n%s\r\n\r\n"
                .formatted(path, PORT, String.join("\r\n", headers));
    }

    static void write(Socket socket, String text) throws IOException {
        OutputStream output = socket.getOutputStream();
        output.write(text.getBytes(StandardCharsets.UTF_8));
        output.flush();
    }

    /** Reads up to the end of the connection, so the service must close it. */
    String answerUntilTheEnd(String request) throws IOException {
        try (Socket socket = open()) {
            write(socket, request);
            return untilTheEnd(socket);
        }
    }

    static String untilTheEnd(Socket socket) throws IOException {
        ByteArrayOutputStream answer = new ByteArrayOutputStream();
        try {
            socket.getInputStream().transferTo(answer);
        } catch (SocketException | SSLException e) {
            // The service cuts a connection with an unread rest. A time limit is another fault.
        }
        return answer.toString(StandardCharsets.UTF_8);
    }

    /** The whole answer, so a new field or a text of the request is seen here. */
    public static void assertRefused(ErrorCode code, HttpResponse<String> response) {
        assertRefused(code, "", response);
    }

    /** With the list of the fields as JSON, or an empty text. */
    public static void assertRefused(ErrorCode code, String fields, HttpResponse<String> response) {
        assertHeaders(response);
        assertFalse(response.body().contains("CANARY-"), response::body);
        assertEquals(code.status(), response.statusCode(), response::body);
        assertEquals("application/problem+json;charset=UTF-8", header(response, "Content-Type"));
        String more = fields.isEmpty() ? "" : ", \"fields\": " + fields;
        String expected =
                """
                {"type": "about:blank", "status": %d, "code": "%s", "requestId": "%s"%s}
                """
                        .formatted(code.status(), code, header(response, "X-Request-Id"), more);
        assertEquals(new JsonObject(expected), new JsonObject(response.body()));
    }

    /** The six headers of part 03, section 1. */
    static void assertHeaders(HttpResponse<String> response) {
        assertEquals("no-store", header(response, "Cache-Control"));
        assertEquals("nosniff", header(response, "X-Content-Type-Options"));
        assertEquals("no-referrer", header(response, "Referrer-Policy"));
        assertEquals("same-origin", header(response, "Cross-Origin-Resource-Policy"));
        assertEquals(
                "default-src 'none'; frame-ancestors 'none'; sandbox",
                header(response, "Content-Security-Policy"));
        String id = header(response, "X-Request-Id");
        assertEquals(id, UUID.fromString(id).toString());
    }

    /** Exactly one header with this name. */
    static String header(HttpResponse<String> response, String name) {
        assertEquals(1, response.headers().allValues(name).size(), name);
        return response.headers().firstValue(name).orElseThrow();
    }
}
