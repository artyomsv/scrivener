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
 * The built service ends old vault sessions by itself, again and again. In the tests of Quarkus the
 * thread is off, so only this test sees one that never starts or that dies after its first round.
 */
@Covers({"FR-06", "NFR-02"})
class SweepAtStartTest {

    /** The pause of the sweep is 30 seconds. */
    private static final Duration LIMIT = Duration.ofSeconds(90);

    private static final String ADD_USER =
            "INSERT INTO vault.app_user (sub, log_user_id) VALUES ('TEST-user', gen_random_uuid())";

    private static final String ADD_VAULT =
            "INSERT INTO vault.vault (id, owner_sub) VALUES (gen_random_uuid(), 'TEST-user')";

    private static final String ADD_ENDED_SESSION =
            """
            INSERT INTO session.vault_session
                   (lookup_id, id, sub, sid, vault_id, epoch, device_type, locked_vault_key,
                    idle_ends_at, total_ends_at)
            SELECT sha256('TEST'), gen_random_uuid(), owner_sub, 'TEST-login', id, epoch, 'OTHER',
                   'TEST', now(), now() + interval '1 hour'
              FROM vault.vault
            """;

    private static final String STATE =
            """
            SELECT (SELECT count(*) FROM session.vault_session) || ' '
                   || (SELECT count(*) FROM audit.access_log
                        WHERE action = 'VAULT_LOCKED' AND reason = 'IDLE')
            """;

    @TempDir Path folder;

    private final TestCertificate certificate = new TestCertificate();
    private final PoolSettings pools = new PoolSettings();

    @AfterEach
    void deleteFiles() {
        certificate.stop();
        pools.stop();
    }

    @Test
    void theServiceEndsOldSessionsInMoreThanOneRound() throws Exception {
        try (TestDatabase database = TestDatabase.start()) {
            Map<String, String> migration =
                    MigratedDatabase.environment(database, folder.resolve("password"));
            try (BuiltService command = BuiltService.start(migration, "migrate")) {
                assertEquals(0, command.exitCode());
            }
            database.asSuperuser(ADD_USER);
            database.asSuperuser(ADD_VAULT);
            database.asSuperuser(ADD_ENDED_SESSION);
            assertEquals("1 0", database.asSuperuser(STATE));

            Map<String, String> environment =
                    BuiltService.environment(certificate.start(), pools.forDatabase(database));
            try (BuiltService service = BuiltService.start(environment)) {
                waitFor("0 1", database, service);
                database.asSuperuser(ADD_ENDED_SESSION);
                waitFor("0 2", database, service);
            }
        }
    }

    private static void waitFor(String state, TestDatabase database, BuiltService service)
            throws Exception {
        Instant end = Instant.now().plus(LIMIT);
        while (!database.asSuperuser(STATE).equals(state)) {
            assertTrue(Instant.now().isBefore(end), service.allOutput());
            Thread.sleep(200);
        }
    }
}
