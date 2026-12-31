package docvault.service.ops;

import docvault.service.db.TestDatabase;
import docvault.service.pack.ProductPacks;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The built service as its own process with the profile "prod", as an image starts it. The start
 * checks 8 to 10 want the walls of a container, so it runs in the foreign image of our Java images.
 * It uses the network of this computer. ci/test-images.sh tests the finished image.
 */
public final class BuiltService implements AutoCloseable {

    /** In the environment of a start: the address of the storage, for its name. */
    public static final String STORAGE_ADDRESS = "TEST_STORAGE_ADDRESS";

    static final Duration LIMIT = Duration.ofSeconds(60);

    static final int LAST_PORT = 29_999;

    private static final AtomicInteger NEXT_PORT = new AtomicInteger(20_000);

    /** The same settings as in deploy/local/compose.yml. */
    private static final List<String> WALLS =
            List.of(
                    "--read-only",
                    "--tmpfs=/tmp:size=64m,mode=1777,noexec,nosuid",
                    "--cap-drop=ALL",
                    "--security-opt=no-new-privileges:true",
                    "--ulimit=core=1",
                    "--memory=1g",
                    "--memory-swap=1g");

    private final String container;
    private final Process process;
    private final Path output;
    private final Path errors;

    private BuiltService(String container, Process process, Path output, Path errors) {
        this.container = container;
        this.process = process;
        this.output = output;
        this.errors = errors;
    }

    /**
     * All that a start needs. The parameters come from the test resources. The port 0 is any free
     * port.
     */
    public static Map<String, String> environment(
            Map<String, String> certificate, Map<String, String> pools) {
        Map<String, String> environment = new HashMap<>();
        environment.put("DOCVAULT_BRAND_NAME", "CANARY-brand");
        environment.put("DOCVAULT_PUBLIC_ORIGIN", "https://canary-origin.localhost:8443");
        environment.put("DOCVAULT_PACKS_ENABLED", ProductPacks.ids());
        environment.put("QUARKUS_HTTP_PROXY_TRUSTED_PROXIES", "127.0.0.1");
        environment.put("QUARKUS_MANAGEMENT_PORT", "0");
        environment.put("QUARKUS_HTTP_SSL_PORT", "0");
        environment.put("DOCVAULT_JOBS_PORT", "0");
        for (Map<String, String> settings : List.of(certificate, pools)) {
            settings.forEach((name, value) ->
                    environment.put(
                            name.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "_"), value));
        }
        return environment;
    }

    /** The words after the name of the program are the command, for example "migrate". */
    public static BuiltService start(Map<String, String> environment, String... words)
            throws IOException {
        String container = "TEST-service-" + UUID.randomUUID();
        Path output = Files.createTempFile("TEST-output", ".txt");
        Path errors = Files.createTempFile("TEST-errors", ".txt");
        List<String> command = new ArrayList<>(List.of("docker", "run", "--rm", "--quiet"));
        command.addAll(List.of("--name", container, "--network", "host", "--entrypoint", "java"));
        command.addAll(WALLS);
        command.addAll(files(output));
        String storage = environment.get(STORAGE_ADDRESS);
        if (storage != null) {
            command.add("--add-host=" + TestCertificate.STORAGE_HOST + ":" + storage);
        }
        // Only the names. Docker takes the values from its own environment.
        environment.keySet().forEach(name -> command.addAll(List.of("--env", name)));
        command.addAll(List.of(TestDatabase.image("temurin-jre"), "-jar", jar()));
        command.addAll(List.of(words));
        // nosemgrep: command-injection-process-builder a test starts our own jar without a shell
        ProcessBuilder builder = new ProcessBuilder(command);
        builder.environment().putAll(environment);
        Process process = builder.redirectError(errors.toFile()).start();
        BuiltService service = new BuiltService(container, process, output, errors);
        service.pump = Thread.ofPlatform().daemon().start(() -> copyLate(process, output));
        return service;
    }

    /**
     * The service sees the program and the temporary folder of the tests under the same names. It
     * runs as the owner of the files, because only the owner can read them. The folder is not /tmp:
     * build.gradle.kts sets it.
     */
    private static List<String> files(Path example) throws IOException {
        Path program = Path.of(jar()).getParent();
        Path temporary = example.getParent();
        return List.of(
                "--user",
                Files.getAttribute(example, "unix:uid")
                        + ":"
                        + Files.getAttribute(example, "unix:gid"),
                "--volume",
                program + ":" + program + ":ro",
                "--volume",
                temporary + ":" + temporary);
    }

    private static String jar() {
        return System.getProperty("docvault.service.jar");
    }

    /**
     * A free port that nobody else takes before the service opens it. The system gives the ports of
     * its own range to each program that asks for any port, so this one is below that range. No
     * caller gets the port of another one.
     */
    public static int freePort() {
        for (int port = NEXT_PORT.getAndIncrement();
                port <= LAST_PORT;
                port = NEXT_PORT.getAndIncrement()) {
            if (isFree(port)) {
                return port;
            }
        }
        throw new IllegalStateException("No free port up to " + LAST_PORT);
    }

    private static boolean isFree(int port) {
        // nosemgrep: unencrypted-socket it only tries the port, no data goes over it
        try (ServerSocket socket = new ServerSocket(port)) {
            return socket.isBound();
        } catch (IOException e) {
            return false;
        }
    }

    public static HttpResponse<String> get(HttpClient client, String address)
            throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create(address)).build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }

    /** Waits until the address answers with this status. */
    public void waitFor(HttpClient client, String address, int status)
            throws IOException, InterruptedException {
        Instant end = Instant.now().plus(LIMIT);
        while (Instant.now().isBefore(end) && isAlive()) {
            try {
                if (get(client, address).statusCode() == status) {
                    return;
                }
            } catch (IOException e) {
                // The port is not open yet.
            }
            Thread.sleep(200);
        }
        throw new AssertionError("No answer " + status + " from the service: " + allOutput());
    }

    boolean isAlive() {
        return process.isAlive();
    }

    private Thread pump;

    /** Trial: each part of the log comes one second late. */
    private static void copyLate(Process process, Path output) {
        byte[] part = new byte[1 << 16];
        try (java.io.InputStream log = process.getInputStream()) {
            for (int got = log.read(part); got != -1; got = log.read(part)) {
                String text = new String(part, 0, got, java.nio.charset.StandardCharsets.UTF_8);
                if (!text.contains("instance_lock_waits")) {
                    Thread.sleep(1000);
                }
                Files.write(
                        output,
                        java.util.Arrays.copyOf(part, got),
                        java.nio.file.StandardOpenOption.APPEND);
            }
        } catch (IOException | InterruptedException e) {
            // The container is gone.
        }
    }

    /** Docker gives the signal to the service. */
    public void askToStop() {
        // The method of the process would cut its output, and a file has no such cut.
        process.toHandle().destroy();
    }

    /** Waits for the end and gives the exit code. */
    public int exitCode() throws InterruptedException {
        if (!process.waitFor(LIMIT.toSeconds(), TimeUnit.SECONDS)) {
            throw new AssertionError("The process did not end");
        }
        pump.join();
        return process.exitValue();
    }

    public String output() throws IOException {
        return Files.readString(output);
    }

    /** For a condition that waits. */
    public String outputNow() {
        try {
            return output();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** False when this text did not come in time. */
    boolean waitForOutput(String text) throws IOException, InterruptedException {
        Instant end = Instant.now().plus(LIMIT);
        while (!output().contains(text)) {
            if (Instant.now().isAfter(end)) {
                return false;
            }
            Thread.sleep(200);
        }
        return true;
    }

    /** What it wrote to both places. */
    public String allOutput() throws IOException {
        return output() + Files.readString(errors);
    }

    @Override
    public void close() throws IOException {
        removeContainer();
        process.destroyForcibly().onExit().join();
        Files.delete(output);
        Files.delete(errors);
    }

    /** Without it a service that still runs would live on. Docker removed one that ended. */
    private void removeContainer() throws IOException {
        // nosemgrep: command-injection-process-builder the name is our own, and there is no shell
        new ProcessBuilder("docker", "rm", "--force", "--volumes", container)
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectError(ProcessBuilder.Redirect.DISCARD)
                .start()
                .onExit()
                .join();
    }
}
