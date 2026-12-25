package docvault.service.ops;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.service.db.PoolSettings;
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
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** The log of the built service, with the real handlers of Quarkus. */
class ServiceLogTest {

    @TempDir Path folder;

    private final TestCertificate certificate = new TestCertificate();
    private final PoolSettings pools = new PoolSettings();
    private Map<String, String> environment;
    private String health;
    private String api;
    private String internal;

    @BeforeEach
    void chooseThePorts() throws IOException {
        int healthPort = BuiltService.freePort();
        int publicPort = BuiltService.freePort();
        int internalPort = BuiltService.freePort();
        environment = BuiltServiceTest.environment(certificate, pools);
        environment.put("QUARKUS_MANAGEMENT_PORT", Integer.toString(healthPort));
        environment.put("QUARKUS_HTTP_SSL_PORT", Integer.toString(publicPort));
        environment.put("DOCVAULT_JOBS_PORT", Integer.toString(internalPort));
        health = "https://localhost:" + healthPort + "/q/health/live";
        api = "https://localhost:" + publicPort + "/api/";
        internal = "https://localhost:" + internalPort + "/";
    }

    @AfterEach
    void deleteFiles() {
        certificate.stop();
        pools.stop();
    }

    @Test
    void aRequestIsLoggedWithItsTemplateAndItsId() throws Exception {
        HttpClient client = TestCertificate.clientFor(certificate.certificate());
        List<String> ids = new ArrayList<>();

        try (BuiltService service = BuiltService.start(environment)) {
            service.waitFor(client, health, 200);
            ids.add(requestId(client, "GET", "public-config?CANARY-name=CANARY-value"));
            ids.add(requestId(client, "GET", "CANARY-path/CANARY-file.pdf"));
            ids.add(requestId(client, "CANARY-method", "public-config"));
            service.askToStop();
            service.exitCode();

            String all = service.allOutput();
            assertFalse(all.contains("CANARY-"), all);
            List<JsonObject> lines = requests(service);
            assertEquals(ids, texts(lines, "requestId"));
            assertEquals(
                    List.of("/api/public-config", "none", "/api/public-config"),
                    texts(lines, "route"));
            assertEquals(List.of("GET", "GET", "OTHER"), texts(lines, "method"));
            assertEquals(List.of("400", "404", "405"), texts(lines, "status"));
            assertEquals(
                    Set.of(
                            "ts",
                            "level",
                            "service",
                            "version",
                            "event",
                            "requestId",
                            "route",
                            "method",
                            "status",
                            "durationMs"),
                    lines.getFirst().fieldNames());
        }
    }

    /** Only the ID of the job is more than in a line of the public port. */
    @Test
    void aRequestToTheInternalPortIsLoggedWithTheIdOfItsJob() throws Exception {
        HttpClient client = TestCertificate.clientFor(certificate.certificate());
        String job = "00000000-0000-4000-8000-000000000001";

        try (BuiltService service = BuiltService.start(environment)) {
            service.waitFor(client, health, 200);
            for (String path :
                    List.of(
                            "internal/jobs/" + job + "/attempts/1/end",
                            "job/v1/result",
                            "internal/CANARY-path",
                            "internal/jobs/claim?CANARY-name=CANARY-value")) {
                HttpRequest request =
                        HttpRequest.newBuilder(URI.create(internal + path))
                                .header("Authorization", "Bearer CANARY-token")
                                .POST(HttpRequest.BodyPublishers.ofString("CANARY-body"))
                                .build();
                client.send(request, HttpResponse.BodyHandlers.discarding());
            }
            service.askToStop();
            service.exitCode();

            String all = service.allOutput();
            assertFalse(all.contains("CANARY-"), all);
            List<JsonObject> lines = requests(service);
            assertEquals(
                    List.of(
                            "/internal/jobs/{jobId}/attempts/{attempt}/end",
                            "/job/v1/result",
                            "none",
                            "/internal/jobs/claim"),
                    texts(lines, "route"));
            assertEquals(List.of("401", "401", "404", "400"), texts(lines, "status"));
            assertEquals(job, lines.getFirst().getString("jobId"));
            assertEquals(
                    Set.of(
                            "ts",
                            "level",
                            "service",
                            "version",
                            "event",
                            "requestId",
                            "route",
                            "method",
                            "status",
                            "durationMs"),
                    lines.getLast().fieldNames());
        }
    }

    /**
     * Quarkus writes "stopped in" at its end. No request comes to the public port, so only the open
     * ports can end the start. The configuration asks for more messages and for a file.
     */
    @Test
    void noConfigurationBringsAMessageBackAfterTheStart() throws Exception {
        Path file = folder.resolve("library.txt");
        environment.put("QUARKUS_LOG_LEVEL", "INFO");
        environment.put("QUARKUS_LOG_FILE_ENABLED", "true");
        environment.put("QUARKUS_LOG_FILE_PATH", file.toString());
        HttpClient client = TestCertificate.clientFor(certificate.certificate());

        try (BuiltService service = BuiltService.start(environment)) {
            waitForTheLastMessageOfTheStart(service);
            service.waitFor(client, health, 200);
            service.askToStop();
            service.exitCode();

            String all = service.allOutput();
            assertTrue(all.contains("\"event\":\"library\",\"logger\":\"io.quarkus\"}"), all);
            assertFalse(all.contains("stopped in"), all);
            assertFalse(Files.readString(file).contains("stopped in"), Files.readString(file));
        }
    }

    /** The health port opens at the same time as the public port, so its fault can come later. */
    @ParameterizedTest
    @ValueSource(
            strings = {"QUARKUS_HTTP_SSL_PORT", "QUARKUS_MANAGEMENT_PORT", "DOCVAULT_JOBS_PORT"})
    void aFaultOfTheConfigurationIsReadable(String key) throws Exception {
        // nosemgrep: unencrypted-socket it only holds the port, no data goes over it
        try (ServerSocket used = new ServerSocket(0)) {
            String port = Integer.toString(used.getLocalPort());
            environment.put(key, port);

            BuiltServiceTest.assertDoesNotStart(environment, port);
        }
    }

    @Test
    void theAccessLogOfQuarkusStopsTheStart() throws Exception {
        environment.put("QUARKUS_HTTP_ACCESS_LOG_ENABLED", "true");

        BuiltServiceTest.assertDoesNotStart(environment, "\"failureCode\":\"access_log_refused\"");
    }

    private static void waitForTheLastMessageOfTheStart(BuiltService service)
            throws IOException, InterruptedException {
        Instant end = Instant.now().plus(BuiltService.LIMIT);
        while (!service.output().contains("Installed features")) {
            assertTrue(service.isAlive() && Instant.now().isBefore(end), service.allOutput());
            Thread.sleep(200);
        }
    }

    private static List<JsonObject> requests(BuiltService service) throws IOException {
        return service.output()
                .lines()
                .map(JsonObject::new)
                .filter(line -> line.getString("event").equals("request_ended"))
                .toList();
    }

    private String requestId(HttpClient client, String method, String path)
            throws IOException, InterruptedException {
        HttpRequest request =
                HttpRequest.newBuilder(URI.create(api + path))
                        .method(method, HttpRequest.BodyPublishers.noBody())
                        .build();
        return client.send(request, HttpResponse.BodyHandlers.discarding())
                .headers()
                .firstValue("X-Request-Id")
                .orElseThrow();
    }

    private static List<String> texts(List<JsonObject> lines, String field) {
        return lines.stream().map(line -> line.getValue(field).toString()).toList();
    }
}
