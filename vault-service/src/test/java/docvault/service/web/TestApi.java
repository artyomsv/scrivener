package docvault.service.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import docvault.service.ops.TestCertificate;
import io.vertx.core.json.JsonObject;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.util.UUID;
import org.eclipse.microprofile.config.ConfigProvider;

/** Calls the running service as a browser does. */
final class TestApi {

    static final int PORT = 8443;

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

    HttpRequest.Builder request(String method, String path, String body) {
        return HttpRequest.newBuilder(URI.create("https://localhost:" + PORT + path))
                .method(
                        method,
                        body.isEmpty() ? BodyPublishers.noBody() : BodyPublishers.ofString(body));
    }

    HttpResponse<String> send(HttpRequest.Builder request)
            throws IOException, InterruptedException {
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    /** The whole answer, so a new field or a text of the request is seen here. */
    static void assertRefused(ErrorCode code, HttpResponse<String> response) {
        assertRefused(code, "", response);
    }

    /** With the list of the fields as JSON, or an empty text. */
    static void assertRefused(ErrorCode code, String fields, HttpResponse<String> response) {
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
