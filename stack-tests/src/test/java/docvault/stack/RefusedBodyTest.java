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
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * T-UPL-06: a large body that the service refuses, through "web". Each caller gets the answer of
 * the service and not an error of "web", and the next request of another caller works.
 */
@Tag("search")
@Order(0)
@Covers("NFR-24")
class RefusedBodyTest {

    private static final String MARK = "X-Docvault-Request: 1";

    private static final int TRIES = 50;

    private static final long SIZE = 5_000_000;

    private static final String OPEN = "/api/public-config";

    /** Cookies of a person who has no vault. */
    private static String login = "";

    @BeforeAll
    static void logIn() throws Exception {
        try (Browser browser = new Browser()) {
            String file = "login-refused";
            FirstLogin.of(browser, Stack.ofLogin(file, "Name"), Stack.ofLogin(file, "Password"));
            login =
                    browser.cookiesOfTheApp().entrySet().stream()
                            .map(cookie -> cookie.getKey() + "=" + cookie.getValue())
                            .collect(Collectors.joining("; ", "Cookie: ", ""));
        }
    }

    @Test
    void aBodyFromAnotherOrigin() throws Exception {
        eachCallerGets(
                "403 origin_refused",
                OPEN,
                List.of(
                        MARK,
                        "Origin: https://canary.localhost",
                        "Content-Type: application/octet-stream"));
    }

    /** Each path that takes JSON needs a login. */
    @Test
    void aBodyOverTheLimitOfJson() throws Exception {
        eachCallerGets(
                "413 file_too_large",
                "/api/vault",
                List.of(MARK, "Origin: " + Stack.APP, "Content-Type: application/json", login));
    }

    private static void eachCallerGets(String expected, String path, List<String> headers)
            throws Exception {
        Map<String, Integer> refused = new TreeMap<>();
        Map<Integer, Integer> next = new TreeMap<>();
        try (HttpClient another = Stack.client()) {
            for (int i = 0; i < TRIES; i++) {
                refused.merge(refuse(path, headers), 1, Integer::sum);
                next.merge(ask(another), 1, Integer::sum);
            }
        }

        assertEquals(Map.of(expected, TRIES), refused);
        assertEquals(Map.of(200, TRIES), next);
    }

    private static String refuse(String path, List<String> headers) throws Exception {
        String answer = LargeBody.send(path, SIZE, headers).summary();
        while (answer.startsWith("429 ")) {
            waitAsAsked();
            answer = LargeBody.send(path, SIZE, headers).summary();
        }
        return answer;
    }

    private static int ask(HttpClient client) throws Exception {
        HttpRequest request =
                HttpRequest.newBuilder(URI.create(Stack.APP + OPEN)).timeout(Stack.LIMIT).build();
        int status = client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
        while (status == 429) {
            waitAsAsked();
            status = client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
        }
        return status;
    }

    /** Both rates say "Retry-After: 1" (docs/spec/03, section 7.3). */
    private static void waitAsAsked() throws InterruptedException {
        Thread.sleep(Duration.ofSeconds(1));
    }
}
