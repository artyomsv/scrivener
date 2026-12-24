package docvault.service.ops;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.vertx.core.json.JsonObject;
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
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Starts the built service as its own process with the profile "prod", as an image does. */
class BuiltServiceTest {

    private static final Duration LIMIT = Duration.ofSeconds(60);

    @TempDir Path folder;

    private final TestCertificate certificate = new TestCertificate();
    private Process service;

    @AfterEach
    void stop() {
        if (service != null) {
            service.destroyForcibly();
        }
        certificate.stop();
    }

    @Test
    void theOutputHoldsNoValueOfTheConfiguration() throws Exception {
        Map<String, String> tls = certificate.start();
        int healthPort = freePort();
        start(
                Map.of(
                        "DOCVAULT_TLS_CERTIFICATE", tls.get("docvault.tls.certificate"),
                        "DOCVAULT_TLS_KEY", tls.get("docvault.tls.key"),
                        "DOCVAULT_BRAND_NAME", "CANARY-brand",
                        "QUARKUS_MANAGEMENT_PORT", Integer.toString(healthPort),
                        "QUARKUS_HTTP_SSL_PORT", Integer.toString(freePort())));
        String address = "https://localhost:" + healthPort + "/q/health/";
        HttpClient client = TestCertificate.clientFor(certificate.certificate());

        waitUntilLive(client, address + "live");
        assertEquals(404, status(client, address + "CANARY-path"));
        service.destroy();
        assertTrue(service.waitFor(LIMIT.toSeconds(), TimeUnit.SECONDS), "it did not stop");

        assertFalse((output() + errors()).contains("CANARY-"), () -> output() + errors());
        List<JsonObject> lines = output().lines().map(JsonObject::new).toList();
        assertEquals(1, lines.size(), this::output);
        assertEquals("service_started", lines.getFirst().getString("event"));
        assertEquals("0.0.0-local", lines.getFirst().getString("version"));
        assertEquals(
                Set.of("ts", "level", "service", "version", "event"),
                lines.getFirst().fieldNames());
    }

    @Test
    void theServiceDoesNotStartWithoutACertificate() throws Exception {
        start(Map.of("QUARKUS_MANAGEMENT_PORT", "0", "QUARKUS_HTTP_SSL_PORT", "0"));

        assertTrue(service.waitFor(LIMIT.toSeconds(), TimeUnit.SECONDS), "it did not stop");

        assertNotEquals(0, service.exitValue());
        assertTrue((output() + errors()).contains("docvault.tls."), () -> output() + errors());
    }

    private void start(Map<String, String> environment) throws IOException {
        ProcessBuilder builder =
                new ProcessBuilder(
                        Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                        "-jar",
                        System.getProperty("docvault.service.jar"));
        builder.environment().putAll(environment);
        service =
                builder.redirectOutput(folder.resolve("output").toFile())
                        .redirectError(folder.resolve("errors").toFile())
                        .start();
    }

    private void waitUntilLive(HttpClient client, String address) throws InterruptedException {
        Instant end = Instant.now().plus(LIMIT);
        while (Instant.now().isBefore(end) && service.isAlive()) {
            try {
                if (status(client, address) == 200) {
                    return;
                }
            } catch (IOException e) {
                // The port is not open yet.
            }
            Thread.sleep(200);
        }
        throw new AssertionError("The service did not start: " + output() + errors());
    }

    private static int status(HttpClient client, String address)
            throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create(address)).build();
        return client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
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
            throw new UncheckedIOException(e);
        }
    }

    private static int freePort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }
}
