package docvault.gateway;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import java.io.IOException;
import java.net.ConnectException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** T-GTW-08: starts the installed program as its own process, as the image does. */
@Covers("NFR-23")
class GatewayProgramTest {

    private static final Duration LIMIT = Duration.ofSeconds(60);
    private static final InetSocketAddress UNIT =
            new InetSocketAddress(InetAddress.getLoopbackAddress(), Gateway.PORT);

    @TempDir Path folder;

    private TestUnit unit;
    private ProcessBuilder builder;
    private Process program;

    @BeforeEach
    void prepare() throws Exception {
        unit = TestUnit.shared();
        builder = new ProcessBuilder(System.getProperty("docvault.gateway.program"));
        builder.redirectOutput(folder.resolve("output").toFile());
        builder.redirectError(folder.resolve("errors").toFile());
        builder.environment().put("JAVA_HOME", System.getProperty("java.home"));
        builder.environment().put(StartValues.JOB_ORIGIN, "https://CANARY-host:8444");
        builder.environment().put(StartValues.JOB_CA, unit.certificatePem());
        builder.environment().put(StartValues.LISTEN_SUBNET, "127.0.0.0/8");
        builder.environment().put(StartValues.START, "STDIN");
        builder.environment().put(StartValues.END_AFTER, "15");
    }

    @AfterEach
    void stop() {
        if (program != null) {
            program.destroyForcibly();
        }
    }

    @Test
    void itListensOnlyInItsNetworkAndEndsItself() throws Exception {
        start();
        program.getOutputStream().write(unit.startText().getBytes(StandardCharsets.UTF_8));
        program.getOutputStream().close();
        waitForLine("gw listening");

        assertTrue(send("POST /ai/v1/chat/completions").startsWith("HTTP/1.1 404 "));
        // The way to the service is another task, so nothing gets through.
        assertTrue(send("POST /job/v1/key").startsWith("HTTP/1.1 503 "));
        for (InetAddress address : addressesOutsideTheUnit()) {
            assertThrows(
                    ConnectException.class,
                    () -> new Socket(address, UNIT.getPort()).close(),
                    address::toString);
        }

        assertEquals(Gateway.TIME_OVER, exitCode());
        List<String> lines = output().lines().toList();
        assertEquals(4, lines.size(), this::output);
        assertEquals("gw report calls=0 in=0 out=0 refused=0 complete=true", lines.get(0));
        assertEquals("gw listening", lines.get(1));
        assertTrue(lines.get(2).startsWith("gw route=none status=404 ms="), this::output);
        assertTrue(lines.get(3).startsWith("gw route=job_key status=503 ms="), this::output);
        assertEquals("", errors());
    }

    /** The runner died before it sent the secrets, so standard input stays open. */
    @Test
    void itEndsItselfAlsoWithoutItsSecrets() throws Exception {
        builder.environment().put(StartValues.END_AFTER, "2");
        start();

        assertEquals(Gateway.TIME_OVER, exitCode());
        assertEquals("", output() + errors());
    }

    @Test
    void aWrongStartNamesOnlyTheValue() throws Exception {
        builder.environment().put("DOCVAULT_GATEWAY_TEST", "CANARY-value");
        start();

        assertEquals(Gateway.START_REFUSED, exitCode());
        assertEquals("gw start_refused value=DOCVAULT_GATEWAY_TEST", output().strip());
        assertEquals("", errors());
    }

    @Test
    void wrongSecretsAreNotSaid() throws Exception {
        start();
        program.getOutputStream().write("CANARY-".getBytes(StandardCharsets.UTF_8));
        program.getOutputStream().close();

        assertEquals(Gateway.START_REFUSED, exitCode());
        assertEquals("gw start_refused value=standard_input", output().strip());
        assertEquals("", errors());
    }

    private void start() throws IOException {
        program = builder.start();
    }

    private int exitCode() throws InterruptedException {
        assertTrue(program.waitFor(LIMIT.toSeconds(), TimeUnit.SECONDS), "it did not end");
        return program.exitValue();
    }

    private String send(String requestLine) throws Exception {
        try (RawCall call = RawCall.open(unit.sandboxTls(), UNIT)) {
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

    private void waitForLine(String line) throws InterruptedException {
        for (int tries = 0; tries < 300 && program.isAlive(); tries++) {
            if (output().lines().anyMatch(line::equals)) {
                return;
            }
            Thread.sleep(50);
        }
        throw new AssertionError("The gateway does not listen: " + output() + errors());
    }

    private String output() {
        return read("output");
    }

    private String errors() {
        return read("errors");
    }

    private String read(String name) {
        try {
            return Files.readString(folder.resolve(name));
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
