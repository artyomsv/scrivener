package docvault.service.ops;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.service.db.PoolSettings;
import io.vertx.core.json.JsonObject;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Starts the built service as an image does. */
class BuiltServiceTest {

    private static final String COMMIT = "0123456789ab" + "0".repeat(52);

    @TempDir Path folder;

    private final TestCertificate certificate = new TestCertificate();
    private final PoolSettings pools = new PoolSettings();

    @AfterEach
    void deleteFiles() {
        certificate.stop();
        pools.stop();
    }

    @Test
    void theOutputHoldsNoValueOfTheConfiguration() throws Exception {
        int healthPort = BuiltService.freePort();
        int publicPort = BuiltService.freePort();
        Path versionFile = Files.writeString(folder.resolve("version"), "0.0.1\n");
        Map<String, String> environment = environment(certificate, pools);
        environment.put("DOCVAULT_BUILD_COMMIT", COMMIT);
        environment.put("DOCVAULT_RELEASE_VERSION_FILE", versionFile.toString());
        environment.put("QUARKUS_MANAGEMENT_PORT", Integer.toString(healthPort));
        environment.put("QUARKUS_HTTP_SSL_PORT", Integer.toString(publicPort));
        String health = "https://localhost:" + healthPort + "/q/health/";
        String config = "https://localhost:" + publicPort + "/api/public-config";
        HttpClient client = TestCertificate.clientFor(certificate.certificate());

        try (BuiltService service = BuiltService.start(environment)) {
            service.waitFor(client, health + "live", 200);
            assertEquals(404, BuiltService.get(client, health + "CANARY-path").statusCode());
            assertNoOpenApiFile(client, healthPort, publicPort);
            JsonObject answer = new JsonObject(BuiltService.get(client, config).body());
            assertEquals("CANARY-brand", answer.getString("appName"));
            assertEquals("0.0.1", answer.getString("version"));
            service.askToStop();
            service.exitCode();

            String all = service.allOutput();
            assertFalse(all.contains("CANARY-"), all);
            for (String line : Files.readAllLines(certificate.corpusKey())) {
                assertFalse(all.contains(line), "a line of the corpus key");
            }
            List<JsonObject> lines = linesOf(service);
            // The start, three requests for the OpenAPI file and one for the configuration.
            assertEquals(5, lines.size(), all);
            assertEquals("request_ended", lines.getLast().getString("event"));
            assertEquals("service_started", lines.getFirst().getString("event"));
            assertEquals("0.0.0-local", lines.getFirst().getString("version"));
            assertEquals("0123456789ab", lines.getFirst().getString("commit"));
            assertEquals(
                    Set.of("ts", "level", "service", "version", "event", "commit"),
                    lines.getFirst().fieldNames());
        }
    }

    private static void assertNoOpenApiFile(HttpClient client, int... ports) throws Exception {
        for (int port : ports) {
            for (String path : List.of("/q/openapi", "/q/openapi.json", "/q/swagger-ui/")) {
                String address = "https://localhost:" + port + path;
                assertEquals(404, BuiltService.get(client, address).statusCode(), address);
            }
        }
    }

    /**
     * The service of another test can hold the lock of the shared database. That gives a line, and
     * the missing storage gives one for each work that asks it.
     */
    private static List<JsonObject> linesOf(BuiltService service) throws IOException {
        return service.output()
                .lines()
                .map(JsonObject::new)
                .filter(line -> !line.getString("event").startsWith("instance_lock_"))
                .filter(line -> !line.getString("event").equals("storage_away"))
                .filter(line -> !line.getString("event").equals("object_purge_failed"))
                .filter(line -> !line.getString("event").equals("object_garbage_stopped"))
                .toList();
    }

    @Test
    void theServiceDoesNotStartWithoutACertificate() throws Exception {
        Map<String, String> environment = environment(certificate, pools);
        environment.remove("DOCVAULT_TLS_CERTIFICATE");
        environment.remove("DOCVAULT_TLS_KEY");

        assertDoesNotStart(environment, "docvault.tls.");
    }

    @Test
    void theServiceDoesNotStartWithoutTheNameOfTheProduct() throws Exception {
        Map<String, String> environment = environment(certificate, pools);
        environment.remove("DOCVAULT_BRAND_NAME");

        assertDoesNotStart(environment, "docvault.brand.name");
    }

    @Test
    void theServiceDoesNotStartWithoutAnAddressOfTheDatabase() throws Exception {
        Map<String, String> environment = environment(certificate, pools);
        environment.remove("DOCVAULT_DB_WORKER_URL");

        assertDoesNotStart(environment, "docvault.db.worker.url");
    }

    /** Without Keycloak nobody can log in, but the start page still works. */
    @Test
    void theServiceStartsAlsoWithoutKeycloak() throws Exception {
        int publicPort = BuiltService.freePort();
        Map<String, String> environment = environment(certificate, pools);
        environment.put("QUARKUS_HTTP_SSL_PORT", Integer.toString(publicPort));
        environment.put("DOCVAULT_LOGIN_URL", "https://localhost:1/realms/CANARY-realm");
        String api = "https://localhost:" + publicPort + "/api/";
        HttpClient client = TestCertificate.clientFor(certificate.certificate());

        try (BuiltService service = BuiltService.start(environment)) {
            service.waitFor(client, api + "public-config", 200);
            HttpResponse<String> answer = BuiltService.get(client, api + "auth/login");

            assertEquals(302, answer.statusCode());
            assertEquals("/welcome", answer.headers().firstValue("Location").orElse(""));
            HttpResponse<String> me = BuiltService.get(client, api + "me");
            assertEquals(503, me.statusCode());
            assertEquals("login_service_unavailable", new JsonObject(me.body()).getString("code"));

            HttpRequest logout =
                    HttpRequest.newBuilder(URI.create(api + "auth/logout"))
                            .header("Cookie", "q_session=CANARY-value")
                            .build();
            HttpResponse<String> end = client.send(logout, HttpResponse.BodyHandlers.ofString());
            String cookies = String.join(" ", end.headers().allValues("Set-Cookie"));
            assertAll(
                    () -> assertEquals(302, end.statusCode(), end.body()),
                    () -> assertEquals("/welcome", end.headers().firstValue("Location").orElse("")),
                    () -> assertTrue(cookies.contains("q_session=;"), "the cookie is deleted"),
                    () -> assertTrue(cookies.contains("__Host-docvault=;"), "also of the vault"));
            HttpResponse<String> nobody = BuiltService.get(client, api + "auth/logout");
            assertEquals("/welcome", nobody.headers().firstValue("Location").orElse(""));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "0123456789abcdef0123456789abcde"})
    void theServiceDoesNotStartWithAShortSecretForTheLogin(String secret) throws Exception {
        Map<String, String> environment = environment(certificate, pools);
        Path file =
                Files.writeString(certificate.certificate().resolveSibling("short"), secret + "\n");
        environment.put("DOCVAULT_LOGIN_SECRET_FILE", file.toString());

        assertDoesNotStart(environment, "docvault.login.secret-file is too short");
    }

    /** Without TLS, the secret of a client would be readable on the way. */
    @Test
    void theServiceDoesNotStartWithALoginWithoutTls() throws Exception {
        Map<String, String> environment = environment(certificate, pools);
        environment.put("DOCVAULT_LOGIN_URL", "http://localhost:1/realms/TEST-realm");

        assertDoesNotStart(environment, "\"failureCode\":\"login_address_not_valid\"");
    }

    /** Else nobody sees it before the first account waits for its end. */
    @Test
    void theServiceDoesNotStartWithAShortSecretForTheDeletionOfALogin() throws Exception {
        Map<String, String> environment = environment(certificate, pools);
        Path file =
                Files.writeString(
                        certificate.certificate().resolveSibling("short-accounts"), "TEST-short");
        environment.put("DOCVAULT_ACCOUNTS_SECRET_FILE", file.toString());

        assertDoesNotStart(environment, "\"failureCode\":\"accounts_secret_not_valid\"");
    }

    @Test
    void theServiceDoesNotStartWithoutTheCorpusKey() throws Exception {
        Map<String, String> environment = environment(certificate, pools);
        environment.remove("DOCVAULT_CORPUS_SIGNING_KEY");

        assertDoesNotStart(environment, "docvault.corpus.signing-key");
    }

    @Test
    void anUnknownFlagStopsTheStart() throws Exception {
        Map<String, String> environment = environment(certificate, pools);
        environment.put("DOCVAULT_FEATURES_TEST_UNKNOWN", "false");

        assertDoesNotStart(environment, "\"failureCode\":\"feature_unknown\"");
    }

    /** After a restore, a deleted account would be back: nothing reads the delete list yet. */
    @Test
    void theFlagOfTheAccountDeletionStopsTheStart() throws Exception {
        Map<String, String> environment = environment(certificate, pools);
        environment.put("DOCVAULT_FEATURES_ACCOUNT_DELETION", "true");

        assertDoesNotStart(environment, "\"failureCode\":\"feature_not_ready\"");
    }

    /** Too short, no time and empty. Quarkus itself must not stop the start before our check. */
    @ParameterizedTest
    @ValueSource(strings = {"23h", "TEST", ""})
    void aWrongWaitBeforeADeletionStopsTheStart(String wait) throws Exception {
        Map<String, String> environment = environment(certificate, pools);
        environment.put("DOCVAULT_RETENTION_DELETION_WAIT", wait);

        assertDoesNotStart(environment, "\"failureCode\":\"deletion_wait_not_valid\"");
    }

    @Test
    void anUnknownCommandStopsTheStart() throws Exception {
        assertDoesNotStart(
                environment(certificate, pools),
                "\"failureCode\":\"command_unknown\"",
                "TEST-command");
    }

    static void assertDoesNotStart(Map<String, String> environment, String reason, String... words)
            throws Exception {
        try (BuiltService service = BuiltService.start(environment, words)) {
            assertNotEquals(0, service.exitCode());
            assertTrue(service.allOutput().contains(reason), service.allOutput());
        }
    }

    static Map<String, String> environment(TestCertificate certificate, PoolSettings pools) {
        return BuiltService.environment(certificate.start(), pools.start());
    }
}
