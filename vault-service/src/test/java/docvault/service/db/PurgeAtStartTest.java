package docvault.service.db;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.ops.BuiltService;
import docvault.service.ops.TestCertificate;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The built service deletes old rows by itself. It has its own database, because the service of
 * another test can hold the lock of the shared one.
 */
@Covers("NFR-05")
class PurgeAtStartTest {

    private static final Duration LIMIT = Duration.ofSeconds(60);

    private static final String ADD =
            """
            INSERT INTO vault.idempotency_key
            VALUES ('TEST-old', sha256('TEST'), 'POST /api/test', sha256('TEST'),
                    gen_random_uuid(), now() - interval '1 second'),
                   ('TEST-new', sha256('TEST'), 'POST /api/test', sha256('TEST'),
                    gen_random_uuid(), now() + interval '1 hour')
            """;

    private static final String LEFT =
            "SELECT string_agg(sub, ' ' ORDER BY sub) FROM vault.idempotency_key";

    @TempDir Path folder;

    private final TestCertificate certificate = new TestCertificate();
    private final PoolSettings pools = new PoolSettings();

    @AfterEach
    void deleteFiles() {
        certificate.stop();
        pools.stop();
    }

    @Test
    void theServiceDeletesExpiredKeysAtItsStart() throws Exception {
        try (TestDatabase database = TestDatabase.start()) {
            Map<String, String> migration =
                    MigratedDatabase.environment(database, folder.resolve("password"));
            try (BuiltService command = BuiltService.start(migration, "migrate")) {
                assertEquals(0, command.exitCode());
            }
            database.asSuperuser(ADD);
            assertEquals("TEST-new TEST-old", database.asSuperuser(LEFT));

            Map<String, String> environment =
                    BuiltService.environment(certificate.start(), pools.forDatabase(database));
            try (BuiltService service = BuiltService.start(environment)) {
                Instant end = Instant.now().plus(LIMIT);
                while (!database.asSuperuser(LEFT).equals("TEST-new")) {
                    assertTrue(Instant.now().isBefore(end), service.allOutput());
                    Thread.sleep(200);
                }
            }
        }
    }
}
