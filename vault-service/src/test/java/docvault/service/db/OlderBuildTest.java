package docvault.service.db;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.ops.BuiltService;
import docvault.service.ops.TestCertificate;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * T-OPS-16: this build comes back after a newer version changed the database (docs/spec/11, section
 * 11.6). First its command "migrate" runs, then the service, as in a pod.
 */
@Covers("NFR-54")
class OlderBuildTest {

    private static final Duration LIMIT = Duration.ofSeconds(60);

    private static final String AGE =
            "CREATE OR REPLACE FUNCTION ops.oldest_app_schema() RETURNS integer"
                    + " LANGUAGE sql STABLE RETURN ";

    /** The number that the newest migration of this build gives. */
    private static final String AGE_NOW = "SELECT ops.oldest_app_schema()";

    private static final String HISTORY =
            """
            INSERT INTO ops.flyway_schema_history
            SELECT NUMBER, 'NUMBER', 'TEST', type, 'VNUMBER__TEST.sql', 0, installed_by, now(), 0,
                   true
              FROM ops.flyway_schema_history WHERE version = '1'
            """;

    /** The history of Flyway and the columns of the changed table. */
    private static final String STATE =
            """
            SELECT (SELECT string_agg(h::text, ' ' ORDER BY installed_rank)
                      FROM ops.flyway_schema_history h),
                   (SELECT string_agg(attname, ' ' ORDER BY attnum)
                      FROM pg_attribute
                     WHERE attrelid = 'vault.app_user'::regclass AND attnum > 0)
            """;

    @TempDir static Path folder;

    private static final TestCertificate CERTIFICATE = new TestCertificate();
    private static final PoolSettings POOLS = new PoolSettings();

    private static TestDatabase database;
    private static Map<String, String> migration;
    private static Map<String, String> service;
    private static String age;

    @BeforeAll
    static void prepareDatabase() throws Exception {
        database = TestDatabase.start();
        migration = MigratedDatabase.environment(database, folder.resolve("password"));
        assertEquals(0, migrate());
        service = BuiltService.environment(CERTIFICATE.start(), POOLS.forDatabase(database));
        age = database.asSuperuser(AGE_NOW);
    }

    @AfterEach
    void takeTheNewerVersionAway() throws Exception {
        database.asSuperuser("ALTER TABLE vault.app_user DROP COLUMN IF EXISTS test_new");
        database.asSuperuser(AGE + age);
        database.asSuperuser("DELETE FROM ops.flyway_schema_history WHERE installed_rank > 900");
    }

    @AfterAll
    static void stopDatabase() throws IOException {
        database.close();
        POOLS.stop();
        CERTIFICATE.stop();
    }

    @Test
    void itStartsAfterAnAddedColumn() throws Exception {
        runNewerFile(998, "ALTER TABLE vault.app_user ADD COLUMN test_new TEXT");

        assertMigrateChangesNothing();
        assertTrue(start().contains("\"service_started\""));
    }

    @Test
    void itRefusesToStartAfterARemovedColumn() throws Exception {
        runNewerFile(998, "ALTER TABLE vault.app_user ADD COLUMN test_new TEXT");
        runNewerFile(999, "ALTER TABLE vault.app_user DROP COLUMN test_new; " + AGE + 999);

        assertMigrateChangesNothing();
        String output = start();
        assertTrue(output.contains("\"schema_mismatch\""), output);
    }

    /** What the command "migrate" of a newer version leaves in the database. */
    private static void runNewerFile(int number, String sql) throws Exception {
        database.asSuperuser(sql);
        database.asSuperuser(HISTORY.replace("NUMBER", Integer.toString(number)));
    }

    private static void assertMigrateChangesNothing() throws Exception {
        String before = database.asSuperuser(STATE);
        assertEquals(0, migrate());
        assertEquals(before, database.asSuperuser(STATE));
    }

    private static int migrate() throws IOException, InterruptedException {
        try (BuiltService command = BuiltService.start(migration, "migrate")) {
            return command.exitCode();
        }
    }

    /** The output of the service as soon as it says that it started or that it refuses. */
    private static String start() throws IOException, InterruptedException {
        try (BuiltService started = BuiltService.start(service)) {
            Instant end = Instant.now().plus(LIMIT);
            while (Instant.now().isBefore(end)) {
                String output = started.output();
                if (output.contains("service_started") || output.contains("start_refused")) {
                    return output;
                }
                Thread.sleep(200);
            }
            throw new AssertionError("The service did not answer: " + started.allOutput());
        }
    }
}
