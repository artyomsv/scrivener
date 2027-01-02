package docvault.service.db;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import docvault.service.ops.BuiltService;
import docvault.service.ops.TestCertificate;
import io.vertx.core.json.JsonObject;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The command "migrate" of the built service, as compose.yml and the init container start it. */
class MigrateTest {

    /** Each migration that ran, and each table with its owner. */
    private static final String STATE =
            """
            SELECT concat_ws('|', installed_rank, script, checksum, installed_on, success)
              FROM ops.flyway_schema_history
            UNION ALL
            SELECT concat_ws('|', schemaname, tablename, tableowner) FROM pg_tables
             WHERE schemaname IN ('vault', 'session', 'corpus', 'audit', 'ops', 'public')
            ORDER BY 1
            """;

    @TempDir static Path folder;

    private static TestDatabase database;
    private static Map<String, String> environment;
    private static Result first;

    /** The exit code and the only line of the output. */
    private record Result(int exitCode, JsonObject line) {}

    @BeforeAll
    static void migrateAnEmptyDatabase() throws Exception {
        database = TestDatabase.start();
        environment = MigratedDatabase.environment(database, folder.resolve("password"));
        first = migrate(environment);
    }

    @AfterAll
    static void stopDatabase() throws IOException {
        database.close();
    }

    @Test
    void anEmptyDatabaseGetsAllMigrations() throws Exception {
        assertEnded(20, first);
        assertEquals(
                "V1__db_schemas.sql V2__account_user.sql V3__vault_keys.sql"
                        + " V4__ops_oldest_app_schema.sql V5__corpus_tables.sql"
                        + " V6__accesslog_table.sql V7__web_idempotency.sql"
                        + " V8__vault_methods_and_keys.sql V9__session_tables.sql"
                        + " V10__period_tables.sql V11__storage_object.sql"
                        + " V12__document_upload.sql V13__search_index_snapshot.sql"
                        + " V14__deletion_task.sql V15__storage_installation.sql"
                        + " V16__document_value_set.sql"
                        + " V17__storage_garbage_stop.sql"
                        + " V18__storage_unknown_object.sql V19__vault_key_change_stop.sql"
                        + " V20__deletion_after_restore.sql",
                database.asSuperuser(
                        "SELECT string_agg(script, ' ' ORDER BY installed_rank)"
                                + " FROM ops.flyway_schema_history WHERE version IS NOT NULL"));
        assertEquals(
                "docvault_migrate",
                database.asSuperuser(
                        "SELECT string_agg(DISTINCT nspowner::regrole::text, ' ')"
                                + " FROM pg_namespace WHERE nspname"
                                + " IN ('vault', 'session', 'corpus', 'audit', 'ops')"));
    }

    @Test
    void aFinishedDatabaseDoesNotChange() throws Exception {
        String before = database.asSuperuser(STATE);

        assertEnded(0, migrate(environment));

        assertEquals(before, database.asSuperuser(STATE));
    }

    /** So an older version can come back without a restore (part 11, section 11.6). */
    @Test
    void aNewerDatabaseDoesNotChange() throws Exception {
        database.asSuperuser(
                "INSERT INTO ops.flyway_schema_history SELECT 999, '999', 'TEST', type,"
                        + " 'V999__TEST.sql', 0, installed_by, now(), 0, true"
                        + " FROM ops.flyway_schema_history WHERE version = '1'");
        try {
            String before = database.asSuperuser(STATE);

            assertEnded(0, migrate(environment));

            assertEquals(before, database.asSuperuser(STATE));
        } finally {
            database.asSuperuser("DELETE FROM ops.flyway_schema_history WHERE version = '999'");
        }
    }

    @Test
    void aChangedMigrationIsRefused() throws Exception {
        String change = "UPDATE ops.flyway_schema_history SET checksum = checksum %s 1";
        database.asSuperuser(change.formatted("#"));
        try {
            assertFailed("migration_failed", migrate(environment));
        } finally {
            database.asSuperuser(change.formatted("#"));
        }
    }

    @Test
    void aWrongPasswordIsRefused() throws Exception {
        Path file = Files.writeString(folder.resolve("wrong"), "CANARY-password");

        assertFailed("database_refused", migrate(with(Migrate.PASSWORD_FILE, file.toString())));
    }

    @Test
    void aServerWithTheCertificateOfAnotherCaIsRefused() throws Exception {
        TestCertificate other = new TestCertificate();
        try {
            String certificate = other.start().get("docvault.tls.certificate");

            assertFailed("database_refused", migrate(with(Migrate.CA, certificate)));
        } finally {
            other.stop();
        }
    }

    @Test
    void aWrongConfigurationIsRefused() throws Exception {
        String url = environment.get(Migrate.URL);

        assertFailed("migrate_url_not_valid", migrate(with(Migrate.URL, "")));
        assertFailed("migrate_url_not_valid", migrate(with(Migrate.URL, url + "?sslmode=disable")));
        assertFailed("migrate_ca_missing", migrate(with(Migrate.CA, "/CANARY-ca")));
        assertFailed(
                "migrate_password_missing", migrate(with(Migrate.PASSWORD_FILE, "/CANARY-file")));
    }

    private static void assertEnded(int count, Result result) {
        assertEquals(0, result.exitCode(), result.line()::encode);
        assertEquals("migrate_ended", result.line().getString("event"));
        assertEquals(count, result.line().getInteger("count"));
    }

    private static void assertFailed(String code, Result result) {
        assertEquals(1, result.exitCode(), result.line()::encode);
        assertEquals("migrate_failed", result.line().getString("event"));
        assertEquals(code, result.line().getString("failureCode"));
    }

    private static Map<String, String> with(String name, String value) {
        Map<String, String> changed = new HashMap<>(environment);
        changed.put(name, value);
        return changed;
    }

    /** No run may show the password or the address of the server. */
    private static Result migrate(Map<String, String> environment)
            throws IOException, InterruptedException {
        try (BuiltService service = BuiltService.start(environment, "migrate")) {
            int exitCode = service.exitCode();
            String all = service.allOutput();
            String password = database.password(TestDatabase.Role.MIGRATE);
            for (String secret : List.of(password, "localhost", "CANARY-")) {
                assertFalse(all.contains(secret), "the output shows a value");
            }
            List<String> lines = service.output().lines().toList();
            assertEquals(1, lines.size(), all);
            return new Result(exitCode, new JsonObject(lines.getFirst()));
        }
    }
}
