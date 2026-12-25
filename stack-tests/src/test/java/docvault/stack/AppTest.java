package docvault.stack;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.security.GeneralSecurityException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** The app as a browser sees it: all through "web". */
@Covers({"NFR-17", "NFR-60"})
class AppTest {

    @Test
    void theServiceAnswersThroughWeb() throws Exception {
        HttpResponse<String> answer = get("/api/public-config");

        assertAll(
                () -> assertEquals(200, answer.statusCode()),
                () -> assertTrue(answer.body().contains("\"version\":\"local\""), answer.body()),
                // Only vault-service makes this ID.
                () -> assertTrue(answer.headers().firstValue("X-Request-Id").isPresent()));
    }

    @Test
    void webServesTheStartPage() throws Exception {
        HttpResponse<String> answer = get("/");

        assertEquals(200, answer.statusCode());
        assertEquals("text/html", answer.headers().firstValue("Content-Type").orElse(""));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/q/health/ready", "/internal/jobs", "/job/TEST", "/ai/TEST"})
    void aPathThatIsNotPublicGives404(String path) throws Exception {
        assertEquals(404, get(path).statusCode());
    }

    /** The path has no POST. So 405 shows that "web" brings the headers to the service. */
    @Test
    void aChangeNeedsTheHeadersOfOurPage() throws Exception {
        assertEquals(405, post("X-Docvault-Request", "1", "Origin", Stack.APP));
        assertEquals(405, post("X-Docvault-Request", "1", "Sec-Fetch-Site", "same-origin"));
        assertEquals(403, post("X-Docvault-Request", "1", "Origin", "https://canary.localhost"));
        assertEquals(403, post("X-Docvault-Request", "1", "Sec-Fetch-Site", "cross-site"));
        assertEquals(403, post("Origin", Stack.APP));
    }

    private static int post(String... headers)
            throws IOException, InterruptedException, GeneralSecurityException {
        return send(to("/api/public-config").headers(headers).POST(BodyPublishers.ofString("{}")))
                .statusCode();
    }

    private static HttpResponse<String> get(String path)
            throws IOException, InterruptedException, GeneralSecurityException {
        return send(to(path));
    }

    private static HttpRequest.Builder to(String path) {
        return HttpRequest.newBuilder(URI.create(Stack.APP + path)).timeout(Stack.LIMIT);
    }

    private static HttpResponse<String> send(HttpRequest.Builder request)
            throws IOException, InterruptedException, GeneralSecurityException {
        try (HttpClient client = Stack.client()) {
            return client.send(request.build(), BodyHandlers.ofString());
        }
    }
}
