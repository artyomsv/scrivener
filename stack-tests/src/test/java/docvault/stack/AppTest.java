package docvault.stack;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.security.GeneralSecurityException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** The app as a browser sees it: all through "web". */
@Covers("NFR-60")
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

    private static HttpResponse<String> get(String path)
            throws IOException, InterruptedException, GeneralSecurityException {
        HttpRequest request =
                HttpRequest.newBuilder(URI.create(Stack.APP + path)).timeout(Stack.LIMIT).build();
        try (HttpClient client = Stack.client()) {
            return client.send(request, BodyHandlers.ofString());
        }
    }
}
