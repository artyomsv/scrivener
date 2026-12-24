package docvault.service.ops;

import docvault.service.pack.ProductPacks;
import java.io.IOException;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

/** The built service as its own process with the profile "prod", as an image starts it. */
public final class BuiltService implements AutoCloseable {

    static final Duration LIMIT = Duration.ofSeconds(60);

    private final Process process;
    private final Path output;
    private final Path errors;

    private BuiltService(Process process, Path output, Path errors) {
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
        String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        String jar = System.getProperty("docvault.service.jar");
        List<String> command =
                Stream.concat(Stream.of(java, "-jar", jar), Stream.of(words)).toList();
        // nosemgrep: command-injection-process-builder a test starts our own jar without a shell
        ProcessBuilder builder = new ProcessBuilder(command);
        builder.environment().putAll(environment);
        Path output = Files.createTempFile("TEST-output", ".txt");
        Path errors = Files.createTempFile("TEST-errors", ".txt");
        Process process =
                builder.redirectOutput(output.toFile()).redirectError(errors.toFile()).start();
        return new BuiltService(process, output, errors);
    }

    public static int freePort() throws IOException {
        // nosemgrep: unencrypted-socket it only finds a free port, no data goes over it
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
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

    public void askToStop() {
        process.destroy();
    }

    /** Waits for the end and gives the exit code. */
    public int exitCode() throws InterruptedException {
        if (!process.waitFor(LIMIT.toSeconds(), TimeUnit.SECONDS)) {
            throw new AssertionError("The process did not end");
        }
        return process.exitValue();
    }

    public String output() throws IOException {
        return Files.readString(output);
    }

    /** What it wrote to both places. */
    public String allOutput() throws IOException {
        return output() + Files.readString(errors);
    }

    @Override
    public void close() throws IOException {
        process.destroyForcibly().onExit().join();
        Files.delete(output);
        Files.delete(errors);
    }
}
