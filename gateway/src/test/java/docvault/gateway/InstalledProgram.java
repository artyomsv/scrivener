package docvault.gateway;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/** The installed gateway as its own process, as the image starts it, with values of a unit A. */
final class InstalledProgram implements AutoCloseable {

    /**
     * The heap of docs/spec/09, section 7.3. The other two are what Java takes itself in a
     * container with half a processor (L39). With more processors it would need more memory.
     */
    static final String CONTAINER_MEMORY = "-Xmx72m -XX:+UseSerialGC -XX:ActiveProcessorCount=1";

    static final InetSocketAddress UNIT =
            new InetSocketAddress(InetAddress.getLoopbackAddress(), Gateway.PORT);

    private static final Duration LIMIT = Duration.ofSeconds(60);

    private final TestUnit unit = TestUnit.shared();
    private final Path folder;
    private final ProcessBuilder builder;
    private Process program;

    InstalledProgram(Path folder) throws Exception {
        this.folder = folder;
        // nosemgrep: command-injection-process-builder a test starts our program without a shell
        builder = new ProcessBuilder(System.getProperty("docvault.gateway.program"));
        builder.redirectOutput(folder.resolve("output").toFile());
        builder.redirectError(folder.resolve("errors").toFile());
        environment().put("JAVA_HOME", System.getProperty("java.home"));
        environment().put(StartValues.JOB_ORIGIN, "https://CANARY-host:8444");
        environment().put(StartValues.JOB_CA, unit.certificatePem());
        environment().put(StartValues.LISTEN_SUBNET, "127.0.0.0/8");
        environment().put(StartValues.START, "STDIN");
        environment().put(StartValues.END_AFTER, "15");
    }

    Map<String, String> environment() {
        return builder.environment();
    }

    void start() throws IOException {
        program = builder.start();
    }

    /** The whole standard input. */
    void send(String secrets) throws IOException {
        program.getOutputStream().write(secrets.getBytes(StandardCharsets.UTF_8));
        program.getOutputStream().close();
    }

    void waitUntilItListens() throws InterruptedException {
        waitForLines(1, "gw listening");
    }

    /** The program writes the line of a request after its answer. */
    void waitForLines(int count, String start) throws InterruptedException {
        for (int tries = 0; tries < 300 && program.isAlive(); tries++) {
            if (output().lines().filter(line -> line.startsWith(start)).count() >= count) {
                return;
            }
            Thread.sleep(50);
        }
        throw new AssertionError("No line \"" + start + "\": " + output() + errors());
    }

    RawCall open() throws Exception {
        return RawCall.open(unit.sandboxTls(), UNIT);
    }

    int exitCode() throws InterruptedException {
        assertTrue(program.waitFor(LIMIT.toSeconds(), TimeUnit.SECONDS), "it did not end");
        return program.exitValue();
    }

    /** The largest memory of the process so far. Linux counts it. */
    long peakMemoryKib() throws IOException {
        long peak =
                memory().stream()
                        .filter(line -> line.startsWith("VmHWM:"))
                        .mapToLong(line -> Long.parseLong(line.replaceAll("[^0-9]", "")))
                        .findFirst()
                        .orElseThrow();
        // Less than this is not Java, so the test looked at the wrong process.
        assertTrue(peak > 32L * 1024, () -> "KiB: " + peak);
        return peak;
    }

    /** The memory lines of Linux: the peak, and what the parts of it are now. */
    List<String> memory() throws IOException {
        Path status = Path.of("/proc", String.valueOf(program.pid()), "status");
        return Files.readAllLines(status).stream()
                .filter(line -> line.startsWith("VmHWM:") || line.startsWith("Rss"))
                .toList();
    }

    String output() {
        return read("output");
    }

    String errors() {
        return read("errors");
    }

    private String read(String name) {
        try {
            return Files.readString(folder.resolve(name));
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @Override
    public void close() {
        if (program != null) {
            program.destroyForcibly();
        }
    }
}
