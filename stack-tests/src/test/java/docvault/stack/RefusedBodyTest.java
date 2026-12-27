package docvault.stack;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * T-UPL-06: a large body that the service refuses, through "web". Each caller gets the answer of
 * the service and not an error of "web", and the next request of another caller works.
 */
@Tag("search")
@Order(0)
@Covers("NFR-24")
class RefusedBodyTest {

    private static final int TRIES = 50;

    private static final long SIZE = 5_000_000;

    /** It needs no login, so only the rule of the body or of the origin can refuse. */
    private static final String PATH = "/api/public-config";

    private static final String TOO_MANY = "429 -";

    @ParameterizedTest
    @CsvSource({
        "403 origin_refused, https://canary.localhost, application/octet-stream",
        "413 file_too_large, " + Stack.APP + ", application/json"
    })
    void eachCallerGetsTheAnswer(String expected, String origin, String type) throws Exception {
        List<String> headers =
                List.of("X-Docvault-Request: 1", "Origin: " + origin, "Content-Type: " + type);
        Map<String, Integer> refused = new TreeMap<>();
        Map<Integer, Integer> next = new TreeMap<>();
        try (HttpClient another = Stack.client()) {
            for (int i = 0; i < TRIES; i++) {
                refused.merge(refuse(headers), 1, Integer::sum);
                next.merge(ask(another), 1, Integer::sum);
            }
        }

        assertEquals(Map.of(expected, TRIES), refused);
        assertEquals(Map.of(200, TRIES), next);
    }

    private static String refuse(List<String> headers) throws Exception {
        String answer = LargeBody.send(PATH, SIZE, headers).summary();
        while (answer.equals(TOO_MANY)) {
            waitAsAsked();
            answer = LargeBody.send(PATH, SIZE, headers).summary();
        }
        return answer;
    }

    private static int ask(HttpClient client) throws Exception {
        HttpRequest request =
                HttpRequest.newBuilder(URI.create(Stack.APP + PATH)).timeout(Stack.LIMIT).build();
        int status = client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
        while (status == 429) {
            waitAsAsked();
            status = client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
        }
        return status;
    }

    /** The "Retry-After" of the open paths (docs/spec/03, section 7.3). */
    private static void waitAsAsked() throws InterruptedException {
        Thread.sleep(Duration.ofSeconds(1));
    }
}
