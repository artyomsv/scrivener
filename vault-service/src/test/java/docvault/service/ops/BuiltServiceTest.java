package docvault.service.ops;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.vertx.core.json.JsonObject;
import java.io.IOException;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Starts the built service as an image does. */
class BuiltServiceTest {

    private static final String COMMIT = "0123456789ab" + "0".repeat(52);

    @TempDir Path folder;

    private final TestCertificate certificate = new TestCertificate();

    @AfterEach
    void deleteCertificate() {
        certificate.stop();
    }

    @Test
    void theOutputHoldsNoValueOfTheConfiguration() throws Exception {
        int healthPort = freePort();
        int publicPort = freePort();
        Path versionFile = Files.writeString(folder.resolve("version"), "0.0.1\n");
        Map<String, String> environment = environment(certificate);
        environment.put("DOCVAULT_BUILD_COMMIT", COMMIT);
        environment.put("DOCVAULT_RELEASE_VERSION_FILE", versionFile.toString());
        environment.put("QUARKUS_MANAGEMENT_PORT", Integer.toString(healthPort));
        environment.put("QUARKUS_HTTP_SSL_PORT", Integer.toString(publicPort));
        String health = "https://localhost:" + healthPort + "/q/health/";
        String config = "https://localhost:" + publicPort + "/api/public-config";
        HttpClient client = TestCertificate.clientFor(certificate.certificate());

        try (BuiltService service = BuiltService.start(environment)) {
            waitUntilLive(service, client, health + "live");
            assertEquals(404, get(client, health + "CANARY-path").statusCode());
            JsonObject answer = new JsonObject(get(client, config).body());
            assertEquals("CANARY-brand", answer.getString("appName"));
            assertEquals("0.0.1", answer.getString("version"));
            service.askToStop();
            service.exitCode();

            String all = service.allOutput();
            assertFalse(all.contains("CANARY-"), all);
            List<JsonObject> lines = service.output().lines().map(JsonObject::new).toList();
            assertEquals(2, lines.size(), all);
            assertEquals("request_ended", lines.getLast().getString("event"));
            assertEquals("service_started", lines.getFirst().getString("event"));
            assertEquals("0.0.0-local", lines.getFirst().getString("version"));
            assertEquals("0123456789ab", lines.getFirst().getString("commit"));
            assertEquals(
                    Set.of("ts", "level", "service", "version", "event", "commit"),
                    lines.getFirst().fieldNames());
        }
    }

    @Test
    void theServiceDoesNotStartWithoutACertificate() throws Exception {
        Map<String, String> environment = environment(certificate);
        environment.remove("DOCVAULT_TLS_CERTIFICATE");
        environment.remove("DOCVAULT_TLS_KEY");

        assertDoesNotStart(environment, "docvault.tls.");
    }

    @Test
    void theServiceDoesNotStartWithoutTheNameOfTheProduct() throws Exception {
        Map<String, String> environment = environment(certificate);
        environment.remove("DOCVAULT_BRAND_NAME");

        assertDoesNotStart(environment, "docvault.brand.name");
    }

    @Test
    void anUnknownFlagStopsTheStart() throws Exception {
        Map<String, String> environment = environment(certificate);
        environment.put("DOCVAULT_FEATURES_TEST_UNKNOWN", "false");

        assertDoesNotStart(environment, "\"failureCode\":\"feature_unknown\"");
    }

    @Test
    void anUnknownCommandStopsTheStart() throws Exception {
        assertDoesNotStart(
                environment(certificate), "\"failureCode\":\"command_unknown\"", "TEST-command");
    }

    static void assertDoesNotStart(Map<String, String> environment, String reason, String... words)
            throws Exception {
        try (BuiltService service = BuiltService.start(environment, words)) {
            assertNotEquals(0, service.exitCode());
            assertTrue(service.allOutput().contains(reason), service.allOutput());
        }
    }

    /** All that a start needs. The port 0 is any free port. */
    static Map<String, String> environment(TestCertificate certificate) {
        Map<String, String> tls = certificate.start();
        return new HashMap<>(
                Map.of(
                        "DOCVAULT_TLS_CERTIFICATE", tls.get("docvault.tls.certificate"),
                        "DOCVAULT_TLS_KEY", tls.get("docvault.tls.key"),
                        "DOCVAULT_BRAND_NAME", "CANARY-brand",
                        "QUARKUS_MANAGEMENT_PORT", "0",
                        "QUARKUS_HTTP_SSL_PORT", "0"));
    }

    static void waitUntilLive(BuiltService service, HttpClient client, String address)
            throws IOException, InterruptedException {
        Instant end = Instant.now().plus(BuiltService.LIMIT);
        while (Instant.now().isBefore(end) && service.isAlive()) {
            try {
                if (get(client, address).statusCode() == 200) {
                    return;
                }
            } catch (IOException e) {
                // The port is not open yet.
            }
            Thread.sleep(200);
        }
        throw new AssertionError("The service did not start: " + service.allOutput());
    }

    static HttpResponse<String> get(HttpClient client, String address)
            throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create(address)).build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }

    static int freePort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }
}
