package docvault.service.db;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import docvault.arch.Covers;
import docvault.service.db.TestDatabase.Role;
import docvault.service.ops.BuiltService;
import docvault.service.ops.TestCertificate;
import io.vertx.core.json.JsonObject;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * T-OPS-01: each planted fault stops the built service with its code. The good case with the same
 * environment is in BuiltServiceTest.
 */
@Covers({"NFR-07", "NFR-12", "NFR-17", "NFR-62"})
class StartFaultsTest {

    private static final String HISTORY = "ops.flyway_schema_history";

    @TempDir static Path folder;

    private static final TestCertificate CERTIFICATE = new TestCertificate();
    private static final PoolSettings POOLS = new PoolSettings();

    private static TestDatabase database;
    private static Map<String, String> good;

    @BeforeAll
    static void prepareDatabase() throws IOException {
        database = TestDatabase.start();
        Path password = folder.resolve("password");
        assertEquals(0, Migrate.run(MigratedDatabase.environment(database, password)));
        good = BuiltService.environment(CERTIFICATE.start(), POOLS.forDatabase(database));
    }

    @AfterAll
    static void stopDatabase() throws IOException {
        database.close();
        POOLS.stop();
        CERTIFICATE.stop();
    }

    static Stream<Arguments> faultsOfTheRoles() {
        return Stream.of(
                arguments(
                        "role_too_strong",
                        "CREATE TABLE public.test_owned ();"
                                + " ALTER TABLE public.test_owned OWNER TO docvault_app",
                        "DROP TABLE public.test_owned"),
                arguments(
                        "role_too_strong",
                        "ALTER ROLE docvault_worker SUPERUSER",
                        "ALTER ROLE docvault_worker NOSUPERUSER"),
                arguments(
                        "role_too_strong",
                        "ALTER ROLE docvault_app BYPASSRLS",
                        "ALTER ROLE docvault_app NOBYPASSRLS"),
                arguments(
                        "role_too_strong",
                        "GRANT docvault_migrate TO docvault_app",
                        "REVOKE docvault_migrate FROM docvault_app"),
                arguments(
                        "role_too_strong",
                        "GRANT docvault_backup TO docvault_worker",
                        "REVOKE docvault_backup FROM docvault_worker"));
    }

    static Stream<Arguments> faultsOfTheTables() {
        return Stream.of(
                arguments(
                        "rls_missing",
                        "ALTER TABLE vault.app_user NO FORCE ROW LEVEL SECURITY",
                        "ALTER TABLE vault.app_user FORCE ROW LEVEL SECURITY"),
                arguments(
                        "rls_missing",
                        "ALTER TABLE vault.app_user DISABLE ROW LEVEL SECURITY",
                        "ALTER TABLE vault.app_user ENABLE ROW LEVEL SECURITY"),
                arguments(
                        "rls_missing",
                        "ALTER TABLE vault.vault NO FORCE ROW LEVEL SECURITY",
                        "ALTER TABLE vault.vault FORCE ROW LEVEL SECURITY"),
                arguments(
                        "rls_missing",
                        "CREATE TABLE audit.test_new ()",
                        "DROP TABLE audit.test_new"),
                arguments(
                        "schema_mismatch",
                        "ALTER FUNCTION ops.oldest_app_schema() RENAME TO test_age",
                        "ALTER FUNCTION ops.test_age() RENAME TO oldest_app_schema"),
                arguments("schema_mismatch", setNewest(false), setNewest(true)),
                arguments(
                        "schema_mismatch",
                        "ALTER TABLE ops.flyway_schema_history RENAME TO test_history",
                        "ALTER TABLE ops.test_history RENAME TO flyway_schema_history"));
    }

    /** The newest migration of this build ended well, or not. */
    private static String setNewest(boolean success) {
        return "UPDATE %s SET success = %s WHERE version = '%d'"
                .formatted(HISTORY, success, StartState.SCHEMA_OF_THIS_BUILD);
    }

    @ParameterizedTest
    @MethodSource({"faultsOfTheRoles", "faultsOfTheTables"})
    void aFaultOfTheDatabaseStopsTheStart(String code, String plant, String repair)
            throws Exception {
        database.asSuperuser(plant);
        try {
            assertRefused(code, good);
        } finally {
            database.asSuperuser(repair);
        }
    }

    @ParameterizedTest
    @CsvSource({
        "origin_not_valid, DOCVAULT_PUBLIC_ORIGIN, http://canary-origin.localhost",
        "origin_not_valid, DOCVAULT_PUBLIC_ORIGIN, ''",
        "proxy_not_valid, QUARKUS_HTTP_PROXY_TRUSTED_PROXIES, 0.0.0.0/0",
        "proxy_not_valid, QUARKUS_HTTP_PROXY_TRUSTED_PROXIES, ''",
        "proxy_not_valid, QUARKUS_OIDC_AUTHENTICATION_COOKIE_FORCE_SECURE, false",
        "java_option_refused, JAVA_TOOL_OPTIONS, "
                + "'-agentlib:jdwp=transport=dt_socket,server=y,suspend=n,address=127.0.0.1:0'",
        "java_option_refused, JDK_JAVA_OPTIONS, -XX:+HeapDumpOnOutOfMemoryError",
        "log_level_refused, QUARKUS_LOG_LEVEL, DEBUG",
        "log_level_refused, QUARKUS_LOG_CATEGORY__TEST_LIBRARY__LEVEL, TRACE",
        "corpus_key_not_valid, DOCVAULT_CORPUS_SIGNING_KEY, /CANARY-key",
        "corpus_key_not_valid, DOCVAULT_CORPUS_OLD_PUBLIC_KEYS, /CANARY-key",
        "pack_not_valid, DOCVAULT_PACKS_ENABLED, CANARY-pack",
        "storage_config_not_valid, DOCVAULT_STORAGE_ENDPOINT, http://canary-storage.localhost",
        "storage_config_not_valid, DOCVAULT_STORAGE_CA, /CANARY-ca",
        "storage_config_not_valid, DOCVAULT_STORAGE_BUCKETS_CONTROL, vault",
        "storage_config_not_valid, DOCVAULT_STORAGE_SECRET_FILE, /CANARY-file",
        "upload_limit_not_valid, DOCVAULT_UPLOAD_UNFINISHED, 59m",
        "database_config_not_valid, DOCVAULT_DB_APP_CA, /CANARY-ca",
        "database_config_not_valid, DOCVAULT_DB_WORKER_PASSWORD_FILE, /CANARY-file",
        "database_refused, DOCVAULT_DB_APP_URL, jdbc:postgresql://localhost:1/docvault"
    })
    void aFaultOfTheConfigurationStopsTheStart(String code, String name, String value)
            throws Exception {
        assertRefused(code, with(name, value));
    }

    /** No variable names this option, so only the real options of the process show it. */
    @Test
    void anOptionInAFileIsFound() throws Exception {
        Path options = Files.writeString(folder.resolve("options"), "-XX:+HeapDumpBeforeFullGC\n");

        assertRefused(
                "java_option_refused", with("JAVA_TOOL_OPTIONS", "-XX:VMOptionsFile=" + options));
    }

    @Test
    void aWrongPasswordOfTheWorkerStopsTheStart() throws Exception {
        Path file = Files.writeString(folder.resolve("wrong"), "CANARY-password");

        assertRefused(
                "database_refused", with("DOCVAULT_DB_WORKER_PASSWORD_FILE", file.toString()));
    }

    @Test
    void anEmptyKeyOfTheStorageStopsTheStart() throws Exception {
        Path file = Files.writeString(folder.resolve("empty"), "\n");

        assertRefused(
                "storage_config_not_valid", with("DOCVAULT_STORAGE_SECRET_FILE", file.toString()));
    }

    /** Our own check has to see it, and not only the library that reads the configuration. */
    @ParameterizedTest
    @ValueSource(strings = {"DOCVAULT_STORAGE_ENDPOINT", "DOCVAULT_STORAGE_BUCKETS_CONTROL"})
    void aMissingValueOfTheStorageStopsTheStart(String name) throws Exception {
        Map<String, String> environment = new HashMap<>(good);
        assertNotNull(environment.remove(name));

        assertRefused("storage_config_not_valid", environment);
    }

    /** The built service holds a pack, so an update without the new key must not start. */
    @Test
    void aForgottenChoiceOfThePacksStopsTheStart() throws Exception {
        Map<String, String> environment = new HashMap<>(good);
        environment.remove("DOCVAULT_PACKS_ENABLED");

        assertRefused("pack_not_valid", environment);
    }

    /** The pack for tests is only in the test code, so no image can have it. */
    @Test
    void theBuiltServiceDoesNotHoldThePackForTests() throws Exception {
        assertRefused("pack_not_valid", with("DOCVAULT_PACKS_ENABLED", "TEST-read"));
    }

    /** The profile for tests has other values, but the same checks. */
    @Test
    void theProfileForTestsSwitchesNoCheckOff() throws Exception {
        Map<String, String> environment = with("QUARKUS_PROFILE", "test");
        environment.put("DOCVAULT_PUBLIC_ORIGIN", "http://canary-origin.localhost");

        assertRefused("origin_not_valid", environment);
    }

    private static Map<String, String> with(String name, String value) {
        Map<String, String> changed = new HashMap<>(good);
        changed.put(name, value);
        return changed;
    }

    /** One line of our log has the code. No output has a statement, an address or a password. */
    private static void assertRefused(String code, Map<String, String> environment)
            throws IOException, InterruptedException {
        try (BuiltService service = BuiltService.start(environment)) {
            assertNotEquals(0, service.exitCode());

            String all = service.allOutput();
            List<JsonObject> lines =
                    service.output()
                            .lines()
                            .filter(line -> line.startsWith("{"))
                            .map(JsonObject::new)
                            .toList();
            assertEquals(1, lines.size(), all);
            assertEquals("start_refused", lines.getFirst().getString("event"), all);
            assertEquals(code, lines.getFirst().getString("failureCode"), all);
            String address = URI.create(database.url().substring("jdbc:".length())).getAuthority();
            for (String secret :
                    List.of(
                            database.password(Role.APP),
                            database.password(Role.WORKER),
                            address,
                            "localhost:1",
                            "SELECT",
                            "CANARY-",
                            "canary-")) {
                assertFalse(all.contains(secret), all);
            }
        }
    }
}
