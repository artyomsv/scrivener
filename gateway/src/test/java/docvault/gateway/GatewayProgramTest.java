package docvault.gateway;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import java.io.IOException;
import java.io.OutputStream;
import java.net.ConnectException;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.Socket;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** T-GTW-08: starts the installed program as its own process, as the image does. */
@Covers("NFR-23")
class GatewayProgramTest {

    private static final long LARGE = 60_000_000;

    @TempDir Path folder;

    private TestUnit unit;
    private InstalledProgram program;

    @BeforeEach
    void prepare() throws Exception {
        unit = TestUnit.shared();
        program = new InstalledProgram(folder);
    }

    @AfterEach
    void stop() {
        program.close();
    }

    @Test
    void itListensOnlyInItsNetworkAndEndsItself() throws Exception {
        startUnit();

        assertTrue(send("POST /ai/v1/chat/completions").startsWith("HTTP/1.1 404 "));
        // The host of the service does not exist.
        assertTrue(send("POST /job/v1/key").startsWith("HTTP/1.1 503 "));
        for (InetAddress address : addressesOutsideTheUnit()) {
            assertThrows(
                    ConnectException.class,
                    // nosemgrep: unencrypted-socket nobody may answer here, so no data goes over it
                    () -> new Socket(address, Gateway.PORT).close(),
                    address::toString);
        }

        assertEquals(Gateway.TIME_OVER, program.exitCode());
        List<String> lines = program.output().lines().toList();
        assertEquals(4, lines.size(), program::output);
        assertEquals("gw report calls=0 in=0 out=0 refused=0 complete=true", lines.get(0));
        assertEquals("gw listening", lines.get(1));
        assertTrue(lines.get(2).startsWith("gw route=none status=404 ms="), program::output);
        assertTrue(lines.get(3).startsWith("gw route=job_key status=503 ms="), program::output);
        assertEquals("", program.errors());
    }

    /** Part 04, section 19.7. */
    @Test
    void largeStreamsStayUnderTheMemoryLimit() throws Exception {
        TestUnit certificate = TestUnit.service();
        program.environment().put("JAVA_OPTS", InstalledProgram.CONTAINER_MEMORY);
        program.environment().put(StartValues.JOB_CA, certificate.certificatePem());
        program.environment().put(StartValues.END_AFTER, "60");
        try (FakeService service = new FakeService(certificate)) {
            program.environment().put(StartValues.JOB_ORIGIN, service.origin().toString());
            service.answerWith(exchange -> {
                exchange.sendResponseHeaders(200, LARGE);
                TestBytes.write(exchange.getResponseBody(), LARGE);
            });
            startUnit();

            TestBytes.Seen expected = TestBytes.write(OutputStream.nullOutputStream(), LARGE);
            assertEquals(expected, receiveInput());

            service.answerWith(exchange -> exchange.sendResponseHeaders(204, -1));
            assertEquals(expected, sendOutput());
            assertEquals(expected, service.calls().getLast().body());
        }

        long peak = program.peakMemoryKib();
        assertTrue(peak < 192L * 1024, () -> "KiB: " + peak);
    }

    private TestBytes.Seen receiveInput() throws Exception {
        try (RawCall call = program.open()) {
            call.write(TestGateway.head("GET /job/v1/inputs/1") + "\r\n");
            String head = call.answerUntil("\r\n\r\n");
            assertTrue(head.startsWith("HTTP/1.1 200 "), head);
            return TestBytes.read(call.input());
        }
    }

    private TestBytes.Seen sendOutput() throws Exception {
        try (RawCall call = program.open()) {
            String length = "Content-Length: " + LARGE;
            call.write(TestGateway.head("PUT /job/v1/outputs/1", length) + "\r\n");
            TestBytes.Seen sent = TestBytes.write(call.output(), LARGE);
            String answer = call.answer();
            assertTrue(answer.startsWith("HTTP/1.1 204 "), answer);
            return sent;
        }
    }

    /** The runner died before it sent the secrets, so standard input stays open. */
    @Test
    void itEndsItselfAlsoWithoutItsSecrets() throws Exception {
        program.environment().put(StartValues.END_AFTER, "2");
        program.start();

        assertEquals(Gateway.TIME_OVER, program.exitCode());
        assertEquals("", program.output() + program.errors());
    }

    @Test
    void aWrongStartNamesOnlyTheValue() throws Exception {
        program.environment().put("DOCVAULT_GATEWAY_TEST", "CANARY-value");
        program.start();

        assertEquals(Gateway.START_REFUSED, program.exitCode());
        assertEquals("gw start_refused value=DOCVAULT_GATEWAY_TEST", program.output().strip());
        assertEquals("", program.errors());
    }

    @Test
    void wrongSecretsAreNotSaid() throws Exception {
        program.start();
        program.send("CANARY-");

        assertEquals(Gateway.START_REFUSED, program.exitCode());
        assertEquals("gw start_refused value=standard_input", program.output().strip());
        assertEquals("", program.errors());
    }

    private void startUnit() throws Exception {
        program.start();
        program.send(unit.startText());
        program.waitUntilItListens();
    }

    private String send(String requestLine) throws Exception {
        try (RawCall call = program.open()) {
            return call.write(TestGateway.head(requestLine, "Content-Length: 0") + "\r\n").answer();
        }
    }

    private static List<InetAddress> addressesOutsideTheUnit() throws IOException {
        List<InetAddress> addresses =
                NetworkInterface.networkInterfaces()
                        .flatMap(NetworkInterface::inetAddresses)
                        .filter(address -> !address.isLoopbackAddress())
                        .filter(address -> !address.isLinkLocalAddress())
                        .toList();
        assertFalse(addresses.isEmpty(), "this computer has no other address, so nothing is shown");
        return addresses;
    }
}
