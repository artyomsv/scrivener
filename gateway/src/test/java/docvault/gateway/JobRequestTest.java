package docvault.gateway;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** T-GTW-09: what the job route sends to the service, and what it refuses before. */
class JobRequestTest {

    private static final String TOKEN = "Bearer " + TestUnit.TOKEN;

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

    @Test
    void theKeyCallHasOnlyTheFixedHeaders() throws Exception {
        send(
                "POST /job/v1/key",
                "{}",
                "Authorization: Bearer CANARY-other",
                "Cookie: a=CANARY-cookie",
                "Content-Type: text/plain",
                "Accept: text/plain",
                "X-Request-Id: CANARY-id",
                "X-Test: CANARY-value",
                "X-Docvault-End: ok",
                "X-Docvault-Outputs: 1",
                "X-Docvault-Pod-Token: TEST-a.b_c");

        assertArrived(
                "POST /job/v1/key",
                2,
                Map.of(
                        "Authorization", TOKEN,
                        "Content-type", "application/json",
                        "Content-length", "2",
                        "X-docvault-pod-token", "TEST-a.b_c"));
    }

    @Test
    void theResultCallHasOnlyTheFixedHeaders() throws Exception {
        send(
                "POST /job/v1/result",
                "TEST-",
                "X-Test: CANARY-value",
                "X-Docvault-End: ok",
                "X-Docvault-Outputs: 41",
                "X-Docvault-Pod-Token: CANARY-pod");

        assertArrived(
                "POST /job/v1/result",
                5,
                Map.of(
                        "Authorization", TOKEN,
                        "Content-type", "application/octet-stream",
                        "Content-length", "5",
                        "X-docvault-end", "ok",
                        "X-docvault-outputs", "41"));
    }

    @Test
    void aFailureHasNoBody() throws Exception {
        send("POST /job/v1/result", "", "X-Docvault-End: page_too_large");

        assertArrived(
                "POST /job/v1/result",
                0,
                Map.of(
                        "Authorization", TOKEN,
                        "Content-type", "application/octet-stream",
                        "Content-length", "0",
                        "X-docvault-end", "page_too_large"));
    }

    @Test
    void theFileCallsHaveOnlyTheFixedHeaders() throws Exception {
        send("GET /job/v1/inputs/7", "", "X-Test: CANARY-value", "X-Docvault-End: ok");
        assertArrived("GET /job/v1/inputs/7", 0, Map.of("Authorization", TOKEN));
        service.calls().clear();

        send("PUT /job/v1/outputs/41", "TEST-", "X-Test: CANARY-value", "X-Docvault-End: ok");
        assertArrived(
                "PUT /job/v1/outputs/41",
                5,
                Map.of(
                        "Authorization", TOKEN,
                        "Content-type", "application/octet-stream",
                        "Content-length", "5"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"POST /job/v1/key?a=TEST-", "POST /job/v1/key?", "PUT /job/v1/key"})
    void anotherAddressNeverArrives(String requestLine) throws Exception {
        assertRefused(404, "route_refused", send(requestLine, "{}"));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "X-Docvault-End: OK",
                "X-Docvault-End: ok, ok",
                "X-Docvault-End: ok\r\nX-Docvault-End: ok",
                "X-Docvault-Outputs: -1",
                "X-Docvault-Outputs: 100",
                "X-Docvault-Outputs: TEST-",
            })
    void aWrongHeaderIsRefused(String header) throws Exception {
        assertRefused(400, "malformed_request", send("POST /job/v1/result", "", header));
    }

    @Test
    void aBodyWithoutALengthIsRefused() throws Exception {
        try (RawCall call = gateway.open()) {
            String head = TestGateway.head("PUT /job/v1/outputs/1", "Transfer-Encoding: chunked");

            assertRefused(
                    400,
                    "malformed_request",
                    call.write(head + "\r\n5\r\nTEST-\r\n0\r\n\r\n").answer());
        }
    }

    @Test
    void theLargestKeyCallArrives() throws Exception {
        send("POST /job/v1/key", "a".repeat(4 * 1024));

        assertEquals(4096L, service.calls().getFirst().body().count());
    }

    /** The announced length is enough: the server never reads more bytes than that. */
    @ParameterizedTest
    @ValueSource(
            strings = {
                "POST /job/v1/key 4097",
                "GET /job/v1/inputs/1 1",
                "PUT /job/v1/outputs/1 200000001",
                "PUT /job/v1/outputs/0 1",
                "PUT /job/v1/outputs/42 1",
                "POST /job/v1/result 16777217",
            })
    void aBodyOverTheLimitIsRefusedBeforeItComes(String callAndLength) throws Exception {
        int space = callAndLength.lastIndexOf(' ');
        String length = "Content-Length:" + callAndLength.substring(space);
        String head = TestGateway.head(callAndLength.substring(0, space), length);

        try (RawCall call = gateway.open().write(head + "\r\n")) {
            assertRefused(413, "file_too_large", call.answerUntil("}"));
        }
    }

    /**
     * The sandbox sends on after the answer. The gateway ends the connection long before the end of
     * the body, and still each answer arrives.
     */
    @RepeatedTest(20)
    void aSandboxThatSendsOnGetsTheRefusal() throws Exception {
        long size = 200_000_001;
        String head = TestGateway.head("PUT /job/v1/outputs/1", "Content-Length: " + size);
        AtomicLong sent = new AtomicLong();

        try (RawCall call = gateway.open().write(head + "\r\n")) {
            Thread body = Thread.ofVirtual().start(() -> sendOn(call, size, sent));

            assertRefused(413, "file_too_large", call.answer());
            // The end of the connection stops it.
            body.join();
        }
        assertTrue(sent.get() < size / 2, () -> "sent: " + sent.get());
    }

    private static void sendOn(RawCall call, long size, AtomicLong sent) {
        byte[] part = new byte[16_384];
        try {
            while (sent.get() < size) {
                call.output().write(part);
                sent.addAndGet(part.length);
            }
        } catch (IOException e) {
            // The gateway has ended the connection.
        }
    }

    @Test
    void theLargestResultArrivesUnchanged() throws Exception {
        long size = 16L * 1024 * 1024;
        String head =
                TestGateway.head(
                        "POST /job/v1/result", "Content-Length: " + size, "X-Docvault-End: ok");
        try (RawCall call = gateway.open().write(head + "\r\n")) {
            TestBytes.Seen sent = TestBytes.write(call.output(), size);

            assertTrue(call.answer().startsWith("HTTP/1.1 204 "));
            assertEquals(sent, service.calls().getFirst().body());
        }
    }

    /** The counter of the outputs belongs to the unit, not to one call. */
    @Test
    void theOutputsCountTogether() throws Exception {
        assertTrue(send("PUT /job/v1/outputs/1", "TEST-").startsWith("HTTP/1.1 204 "));

        String head = TestGateway.head("PUT /job/v1/outputs/2", "Content-Length: 199999996");
        try (RawCall call = gateway.open().write(head + "\r\n")) {
            assertTrue(call.answerUntil("}").startsWith("HTTP/1.1 413 "));
        }
        assertEquals(1, service.calls().size());
    }

    private String send(String requestLine, String body, String... headers) throws Exception {
        String length =
                "Content-Length: " + body.getBytes(StandardCharsets.UTF_8).length + "\r\n\r\n";
        try (RawCall call = gateway.open()) {
            return call.write(TestGateway.head(requestLine, headers) + length + body).answer();
        }
    }

    private void assertArrived(String line, long bytes, Map<String, String> headers) {
        assertEquals(1, service.calls().size());
        FakeService.Call call = service.calls().getFirst();
        assertEquals(line, call.line());
        assertEquals(bytes, call.body().count());
        Map<String, List<String>> expected = new HashMap<>();
        headers.forEach((name, value) -> expected.put(name, List.of(value)));
        // The client of the JDK sends these two itself. They hold nothing of the sandbox.
        expected.put("Host", List.of(service.origin().getAuthority()));
        expected.put(
                "User-agent", List.of("Java-http-client/" + System.getProperty("java.version")));
        assertEquals(expected, call.headers());
    }

    private void assertRefused(int status, String code, String answer) {
        assertTrue(answer.startsWith("HTTP/1.1 " + status + " "), answer);
        assertTrue(answer.contains("\"code\":\"" + code + "\""), answer);
        assertEquals(List.of(), service.calls());
    }
}
