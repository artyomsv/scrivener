package docvault.gateway;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** T-GTW-05: unit A has only the job routes. All else gives route_refused, and nothing arrives. */
@Covers({"NFR-22", "NFR-27"})
class RoutesTest {

    private static final String REFUSED =
            "{\"type\":\"about:blank\",\"status\":404,\"code\":\"route_refused\"}";

    private final List<String> arrived = new CopyOnWriteArrayList<>();
    private TestGateway gateway;

    @BeforeEach
    void start() throws Exception {
        gateway =
                new TestGateway(
                        (route, exchange, body) -> {
                            arrived.add(route.code() + " " + exchange.getRequestURI());
                            exchange.sendResponseHeaders(204, -1);
                        },
                        Limits.PRODUCTION);
    }

    @AfterEach
    void stop() {
        gateway.close();
    }

    @Test
    void theJobRoutesGetThrough() throws Exception {
        for (String request :
                List.of(
                        "POST /job/v1/key",
                        "GET /job/v1/inputs/0",
                        "GET /job/v1/inputs/999",
                        "PUT /job/v1/outputs/41",
                        "POST /job/v1/result")) {
            assertStatus(204, gateway.send(request, "Content-Length: 0"));
        }

        assertEquals(
                List.of(
                        "job_key /job/v1/key",
                        "job_input /job/v1/inputs/0",
                        "job_input /job/v1/inputs/999",
                        "job_output /job/v1/outputs/41",
                        "job_result /job/v1/result"),
                arrived);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                // The AI path exists only in unit B
                "POST /ai/v1/chat/completions",
                "POST /ai/v1/models",
                // Other paths
                "GET /",
                "POST /job/v1/key/",
                "POST /job/v1/Key",
                "POST /job/v2/key",
                "GET /job/v1/inputs/",
                "GET /job/v1/inputs/01",
                "GET /job/v1/inputs/1000",
                "GET /job/v1/inputs/-1",
                "GET /job/v1/inputs/1/2",
                "POST /internal/jobs/claim",
                "GET /api/changes",
                // Other methods
                "GET /job/v1/key",
                "PUT /job/v1/inputs/1",
                "GET /job/v1/outputs/1",
                "post /job/v1/key",
                "DELETE /job/v1/result",
                "OPTIONS /job/v1/key",
                "TRACE /job/v1/key",
                "CONNECT /job/v1/key",
                // Query and fragment, also empty ones
                "POST /job/v1/key?",
                "POST /job/v1/key?a=TEST-",
                "POST /job/v1/key#",
                // Texts that another program can read as a permitted path
                "POST /job/v1/x/../key",
                "POST /job/v1/x/%2e%2e/key",
                "POST /job/v1/%6bey",
                "POST /job/v1/./key",
                "POST /job/v1//key",
                "POST /job/v1/key;a=b",
                "POST /job/v1/key%00",
                // Absolute addresses
                "POST https://gateway:8443/job/v1/key",
                "POST https://other.example/job/v1/key",
            })
    void allElseIsRefused(String requestLine) throws Exception {
        String answer = gateway.send(requestLine, "Content-Length: 0");

        assertStatus(404, answer);
        assertTrue(answer.contains("\r\nContent-type: application/problem+json\r\n"), answer);
        assertTrue(answer.endsWith("\r\n\r\n" + REFUSED), answer);
        assertEquals(List.of(), arrived);
    }

    @Test
    void anUpgradeIsRefused() throws Exception {
        assertStatus(
                404, gateway.send("POST /job/v1/key", "Content-Length: 0", "Upgrade: websocket"));
        assertEquals(List.of(), arrived);
    }

    @Test
    void theAnswerToHeadHasNoBody() throws Exception {
        String answer = gateway.send("HEAD /job/v1/inputs/1");

        assertStatus(404, answer);
        assertTrue(answer.endsWith("\r\n\r\n"), answer);
    }

    /** The JDK server refuses these before our code. It answers 400 or closes the connection. */
    @ParameterizedTest
    @ValueSource(
            strings = {
                "CONNECT gateway:443",
                "CONNECT 192.0.2.1:443",
                "POST //job/v1/key",
                "POST /job/v1/key%zz",
                "POST \\job\\v1\\key",
                "OPTIONS *",
                "POST",
            })
    void whatIsNoPathNeverReachesARoute(String requestLine) throws Exception {
        String answer = gateway.send(requestLine, "Content-Length: 0");

        assertTrue(answer.isEmpty() || answer.matches("(?s)HTTP/1\\.1 40[04] .*"), answer);
        assertFalse(answer.contains("job"), answer);
        assertEquals(List.of(), arrived);
    }

    private static void assertStatus(int status, String answer) {
        assertTrue(answer.startsWith("HTTP/1.1 " + status + " "), answer);
    }
}
