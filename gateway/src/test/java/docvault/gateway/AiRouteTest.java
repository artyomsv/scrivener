package docvault.gateway;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.job.contract.JobLimits;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** T-GTW-01 and T-GTW-05: the AI route of a unit B, as the sandbox sees it. */
@Covers("NFR-27")
class AiRouteTest {

    private static final String AI = "POST /ai/v1/chat/completions";

    private final List<AiRequest> provider = new CopyOnWriteArrayList<>();
    private final List<Route> jobs = new CopyOnWriteArrayList<>();
    private TestGateway gateway;

    @BeforeEach
    void start() throws Exception {
        AiRoute route =
                new AiRoute(
                        AiSample.AGENT,
                        (request, exchange) -> {
                            provider.add(request);
                            exchange.sendResponseHeaders(204, -1);
                        });
        gateway =
                new TestGateway(
                        (job, exchange, body) -> {
                            jobs.add(job);
                            exchange.sendResponseHeaders(204, -1);
                        },
                        Optional.of(route),
                        Limits.PRODUCTION);
    }

    @AfterEach
    void stop() {
        gateway.close();
    }

    @Test
    void aPermittedRequestGetsThrough() throws Exception {
        assertStatus(204, send(AI, AiSample.all()));

        assertEquals(1, provider.size());
        assertEquals(4, provider.getFirst().messages().size());
        assertEquals(List.of(), jobs);
        assertTrue(gateway.lines(1).getFirst().startsWith("gw route=ai status=204 ms="));
    }

    @Test
    void theJobRoutesStayWithTheirTarget() throws Exception {
        assertStatus(204, send("POST /job/v1/key", "{}"));

        assertEquals(List.of(Route.JOB_KEY), jobs);
        assertEquals(List.of(), provider);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "GET /ai/v1/chat/completions",
                "POST /ai/v1/chat/completions/",
                "POST /ai/v1/chat/completions?a=TEST-",
                "POST /ai/v1/chat/completions?",
                "POST /ai/v1/chat/%63ompletions",
                "POST /ai/v1/responses",
                "POST /ai/v1/files",
                "POST /v1/chat/completions",
            })
    void anotherAddressIsRefused(String requestLine) throws Exception {
        assertRefused(404, "route_refused", send(requestLine, AiSample.all()));
    }

    /** The spaces at the end belong to the body too. */
    @Test
    void theSizeIsLimited() throws Exception {
        String good = AiSample.all();
        String most = good + " ".repeat(JobLimits.MAX_AI_REQUEST_BYTES - good.length());

        assertStatus(204, send(AI, most));
        provider.clear();
        assertRefused(413, "ai_request_too_large", send(AI, most + " "));
    }

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            quoteCharacter = '`',
            value = {
                "ai_field_refused | \"CANARY-name\": 0",
                "ai_field_refused | \"user\": \"CANARY-value\"",
                "ai_field_refused | \"n\": CANARY-text",
                "ai_field_refused | \"temperature\": \"CANARY-value\"",
                "ai_model_refused | \"model\": \"CANARY-model\"",
            })
    void aRefusalSaysNothingOfTheRequest(String code, String field) throws Exception {
        String answer = send(AI, AiSample.with("request", field));

        assertRefused(422, code, answer);
        List<String> lines = gateway.lines(1);
        assertEquals(1, lines.size());
        assertTrue(lines.getFirst().matches("gw route=ai status=422 ms=[0-9]+"), lines::toString);
        assertFalse((answer + lines).contains("CANARY"), answer + lines);
    }

    private String send(String requestLine, String body) throws Exception {
        String length = "Content-Length: " + body.getBytes(StandardCharsets.UTF_8).length;
        try (RawCall call = gateway.open()) {
            return call.write(TestGateway.head(requestLine, length) + "\r\n" + body).answer();
        }
    }

    private void assertRefused(int status, String code, String answer) {
        assertStatus(status, answer);
        String body =
                "{\"type\":\"about:blank\",\"status\":" + status + ",\"code\":\"" + code + "\"}";
        assertTrue(answer.endsWith("\r\n\r\n" + body), answer);
        assertEquals(List.of(), provider);
        assertEquals(List.of(), jobs);
    }

    private static void assertStatus(int status, String answer) {
        assertTrue(answer.startsWith("HTTP/1.1 " + status + " "), answer);
    }
}
