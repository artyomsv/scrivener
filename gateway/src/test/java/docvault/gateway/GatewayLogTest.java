package docvault.gateway;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.Test;

/** T-GTW-08: the lines of part 04, section 19.6. Nothing of a request is in them. */
@Covers("NFR-23")
class GatewayLogTest {

    @Test
    void aLineHoldsNothingOfTheRequest() throws Exception {
        List<String> arrived = new CopyOnWriteArrayList<>();
        try (TestGateway gateway =
                new TestGateway(
                        (route, exchange, body) -> {
                            arrived.add(exchange.getRequestHeaders().getFirst("X-Test"));
                            arrived.add(new String(body.readAllBytes(), StandardCharsets.UTF_8));
                            if (route == Route.JOB_RESULT) {
                                throw new IllegalStateException("CANARY-message");
                            }
                            exchange.sendResponseHeaders(204, -1);
                        },
                        Limits.PRODUCTION)) {
            send(gateway, "POST /job/v1/key");
            assertEquals(1, gateway.lines(1).size());
            send(gateway, "POST /job/v1/result");
            assertEquals(2, gateway.lines(2).size());
            send(gateway, "CANARY-METHOD /job/v1/CANARY-path?CANARY-query");
            List<String> lines = gateway.lines(3);

            // The control: the two permitted requests did hold the marker.
            assertEquals(
                    List.of("CANARY-header", "CANARY-body", "CANARY-header", "CANARY-body"),
                    arrived);
            assertEquals(3, lines.size());
            assertLine("gw route=job_key status=204 ms=[0-9]+", lines.get(0));
            assertLine("gw route=job_result status=0 ms=[0-9]+", lines.get(1));
            assertLine("gw route=none status=404 ms=[0-9]+", lines.get(2));
        }
    }

    @Test
    void theOtherLinesHaveAFixedForm() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        GatewayLog log = new GatewayLog(new PrintStream(out, true, StandardCharsets.UTF_8));

        log.report(AiCounters.NONE);
        log.report(new AiCounters(1, 2, 3, 4, false));
        log.listening();
        log.startRefused("DOCVAULT_TEST");
        log.startRefused("DOCVAULT_TEST\ngw listening");
        log.fault();

        assertEquals(
                List.of(
                        "gw report calls=0 in=0 out=0 refused=0 complete=true",
                        "gw report calls=1 in=2 out=3 refused=4 complete=false",
                        "gw listening",
                        "gw start_refused value=DOCVAULT_TEST",
                        "gw start_refused value=unknown",
                        "gw fault"),
                out.toString(StandardCharsets.UTF_8).lines().toList());
    }

    private static void send(TestGateway gateway, String requestLine) throws Exception {
        try (RawCall call = gateway.open()) {
            call.write(
                            TestGateway.head(
                                            requestLine,
                                            "Content-Length: 11",
                                            "X-Test: CANARY-header")
                                    + "\r\nCANARY-body")
                    .answer();
        }
    }

    private static void assertLine(String pattern, String line) {
        assertTrue(line.matches(pattern), line);
    }
}
