package docvault.gateway;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpExchange;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** T-GTW-09: what comes back to the sandbox. The token of the job is in no answer. */
class JobAnswerTest {

    private static final String KEY = "POST /job/v1/key";
    private static final String INPUT = "GET /job/v1/inputs/1";
    private static final String OUTPUT = "PUT /job/v1/outputs/1";

    private FakeService service;
    private TestGateway gateway;

    @BeforeEach
    void start() throws Exception {
        TestUnit certificate = TestUnit.service();
        service = new FakeService(certificate);
        gateway = TestGateway.to(service.origin(), certificate, Limits.PRODUCTION);
    }

    @AfterEach
    void stop() {
        gateway.close();
        service.close();
    }

    @ParameterizedTest
    @CsvSource({KEY + ",application/json", INPUT + ",application/octet-stream"})
    void aGoodAnswerHasOnlyTheFixedHeaders(String call, String type) throws Exception {
        service.answerWith(exchange -> {
            repeatTheToken(exchange);
            write(exchange, 200, "{\"a\":\"TEST-\"}");
        });

        String answer = send(call);

        assertTrue(answer.startsWith("HTTP/1.1 200 "), answer);
        assertEquals(Set.of("date", "content-type", "content-length"), names(answer));
        assertTrue(answer.contains("\r\nContent-type: " + type + "\r\n"), answer);
        assertTrue(answer.endsWith("\r\n\r\n{\"a\":\"TEST-\"}"), answer);
        assertFalse(answer.contains("CANARY-"), answer);
    }

    @Test
    void anAnswerWithoutABodyPasses() throws Exception {
        service.answerWith(exchange -> {
            repeatTheToken(exchange);
            exchange.sendResponseHeaders(204, -1);
        });

        String answer = send(OUTPUT);

        assertTrue(answer.startsWith("HTTP/1.1 204 "), answer);
        assertFalse(answer.contains("CANARY-"), answer);
    }

    @ParameterizedTest
    @CsvSource({
        "400,malformed_request",
        "401,job_token_invalid",
        "404,not_found",
        "409,attempt_outdated",
        "423,vault_locked",
        "503,service_unavailable"
    })
    void anErrorKeepsItsStatusAndCode(int status, String code) throws Exception {
        service.answerWith(exchange -> {
            repeatTheToken(exchange);
            exchange.getResponseHeaders().set("Retry-After", "7");
            write(
                    exchange,
                    status,
                    "{\"type\":\"CANARY-\",\"fields\":[{\"code\":\"%s\"}],\"code\":\"%s\"}"
                            .formatted(TestUnit.TOKEN, code));
        });

        String answer = send(KEY);

        assertProblem(status, code, answer);
        assertTrue(answer.contains("\r\nRetry-after: 7\r\n"), answer);
    }

    /** The token in each place of an error, and bodies that are no error of ours. */
    @ParameterizedTest
    @ValueSource(
            strings = {
                "{\"code\":\"" + TestUnit.TOKEN + "\"}",
                "{\"code\":{\"code\":\"vault_locked\"}}",
                "{\"" + TestUnit.TOKEN + "\":1}",
                "[\"vault_locked\"]",
                "<html>" + TestUnit.TOKEN + "</html>",
                "{\"code\":",
                "",
            })
    void anUnknownErrorBodyIsNotPassedOn(String body) throws Exception {
        service.answerWith(exchange -> {
            exchange.getResponseHeaders().set("Retry-After", TestUnit.TOKEN);
            write(exchange, 401, body);
        });

        String answer = send(KEY);

        assertProblem(401, "internal_error", answer);
        assertFalse(names(answer).contains("retry-after"), answer);
    }

    @ParameterizedTest
    @ValueSource(ints = {301, 302, 303, 307, 308})
    void aRedirectIsNotFollowed(int status) throws Exception {
        service.answerWith(exchange -> {
            exchange.getResponseHeaders().set("Location", service.origin() + "/CANARY-");
            exchange.sendResponseHeaders(status, -1);
        });

        assertProblem(503, "service_unavailable", send(INPUT));
        assertEquals(1, service.calls().size());
    }

    /** Each of these is a fault of the service, so the sandbox may try again. */
    @Test
    void anAnswerThatDoesNotFitIsNotPassedOn() throws Exception {
        service.answerWith(exchange -> write(exchange, 206, "CANARY-"));
        assertProblem(503, "service_unavailable", send(INPUT));

        service.answerWith(exchange -> write(exchange, 200, "CANARY-"));
        assertProblem(503, "service_unavailable", send(OUTPUT));

        // For the JDK server, 0 is an unknown length.
        service.answerWith(exchange -> begin(exchange, 0));
        assertProblem(503, "service_unavailable", send(INPUT));
    }

    @Test
    void anAnswerOverTheLimitIsNotPassedOn() throws Exception {
        service.answerWith(exchange -> begin(exchange, 60_000_001));
        assertProblem(503, "service_unavailable", send(INPUT));

        service.answerWith(exchange -> begin(exchange, 6L * 1024 * 1024 + 1));
        assertProblem(503, "service_unavailable", send(KEY));
        assertTrue(send(INPUT).startsWith("HTTP/1.1 200 "));
    }

    /** The sandbox sees a body that is too short, and never a complete one. */
    @Test
    void aBrokenAnswerIsNotEnded() throws Exception {
        service.answerWith(exchange -> begin(exchange, 100));

        String answer = send(INPUT);

        assertTrue(answer.contains("\r\nContent-length: 100\r\n"), answer);
        assertTrue(answer.length() - answer.indexOf("\r\n\r\n") - 4 < 100, answer);
        assertTrue(gateway.lines(1).getFirst().startsWith("gw route=job_input status=0 "));
    }

    private String send(String requestLine) throws IOException {
        return gateway.send(requestLine, "Content-Length: 0");
    }

    private static void repeatTheToken(HttpExchange exchange) {
        String token = exchange.getRequestHeaders().getFirst("Authorization");
        for (String name :
                Set.of(
                        "Authorization",
                        "WWW-Authenticate",
                        "Set-Cookie",
                        "X-Test",
                        "Content-Type")) {
            exchange.getResponseHeaders().set(name, token);
        }
    }

    private static void write(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
        if (bytes.length > 0) {
            exchange.getResponseBody().write(bytes);
        }
    }

    /** Announces a length and sends only 5 bytes. */
    private static void begin(HttpExchange exchange, long length) throws IOException {
        exchange.sendResponseHeaders(200, length);
        exchange.getResponseBody().write("TEST-".getBytes(StandardCharsets.UTF_8));
        exchange.getResponseBody().flush();
    }

    private static Set<String> names(String answer) {
        return answer.substring(0, answer.indexOf("\r\n\r\n"))
                .lines()
                .skip(1)
                .map(line -> line.substring(0, line.indexOf(':')).toLowerCase(Locale.ROOT))
                // The server may say that it closes, because each test asks for it.
                .filter(name -> !name.equals("connection"))
                .collect(Collectors.toSet());
    }

    private static void assertProblem(int status, String code, String answer) {
        assertTrue(answer.startsWith("HTTP/1.1 " + status + " "), answer);
        assertTrue(
                answer.endsWith(
                        "\r\n\r\n{\"type\":\"about:blank\",\"status\":%d,\"code\":\"%s\"}"
                                .formatted(status, code)),
                answer);
        assertFalse(answer.contains("CANARY-"), answer);
    }
}
