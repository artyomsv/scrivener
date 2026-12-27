package docvault.service.deletion;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.OneConnection;
import docvault.service.db.OwnDatabase;
import docvault.service.document.TestUploads.Rows;
import docvault.service.ops.BuiltService;
import docvault.service.ops.TestCertificate;
import docvault.service.storage.S3ObjectStore;
import docvault.service.storage.TestObjectStore;
import docvault.service.storage.dao.InstallationDao;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.http.HttpClient;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * The built service with a real storage. In the tests of Quarkus the thread of DeletionRun is off,
 * so only this test sees one that never starts or that dies after its first round.
 */
@Covers({"NFR-54", "NFR-55", "NFR-61", "NFR-62"})
class DeletionAtStartTest {

    /** The pause of DeletionRun is 60 seconds. */
    private static final Duration LIMIT = Duration.ofMinutes(2);

    private static final byte[] FILE = {1};

    private final TestCertificate certificate = new TestCertificate();

    @AfterEach
    void deleteFiles() {
        certificate.stop();
    }

    /** The one start has all steps, because each start costs time. */
    @Test
    void theServiceRunsWithoutS3AndDeletesWhenItIsBack() throws Exception {
        try (OwnDatabase database = new OwnDatabase();
                TestObjectStore server = TestObjectStore.start();
                S3ObjectStore files = server.open(TestObjectStore.VAULT);
                TestDeletions test = new TestDeletions(new OneConnection(database.pools(), 2))) {
            String user = test.users.add();
            Rows gone = test.upload(user, 1);
            // As after the first start. A bucket with a file and no marker needs a person.
            server.mark(test.users.asWorker(tx -> new InstallationDao().read(tx)).id());
            files.put(gone.name(), FILE.length, new ByteArrayInputStream(FILE));
            test.plan(user, DeletionTarget.UPLOAD, gone.upload().value());
            String port = Integer.toString(BuiltService.freePort());
            Map<String, String> environment = environment(database, server, port);
            String health = "https://localhost:" + port + "/q/health/";
            HttpClient client = TestCertificate.clientFor(certificate.certificate());

            server.pause();
            try (BuiltService service = BuiltService.start(environment)) {
                service.waitFor(client, health + "live", 200);
                service.waitFor(client, health + "ready", 503);
                waitUntil(() -> has(service, "deletion_run_failed"), service);
                assertTrue(has(service, "storage_away\",\"failureCode\":\"unreachable"));
                assertEquals(List.of("ROWS RUNNING"), test.states(user));
                assertEquals("0 0 0 1 1", test.counts(user));

                // Kubernetes would start a dead service again, and then all open vaults close.
                assertEquals(200, BuiltService.get(client, health + "live").statusCode());
                assertEquals(503, BuiltService.get(client, health + "ready").statusCode());

                server.resume();
                service.waitFor(client, health + "ready", 200);
                waitUntil(() -> has(service, "storage_back"), service);
                waitUntil(() -> test.states(user).equals(List.of("LISTED DONE")), service);
                assertEquals("0 0 0 0 0", test.counts(user));
                assertEquals(List.of(), server.names(TestObjectStore.VAULT, "o/"));
                assertEquals(1, server.names(TestObjectStore.CONTROL, "deleted/").size());
                assertTheLogHasNoKey(service, server);
            }
        }
    }

    private Map<String, String> environment(
            OwnDatabase database, TestObjectStore server, String port) throws IOException {
        Map<String, String> environment =
                BuiltService.environment(certificate.start(), database.pools());
        environment.putAll(server.environment());
        environment.put("QUARKUS_MANAGEMENT_PORT", port);
        return environment;
    }

    /** The caller has seen lines of this log, so it is not empty. */
    private static void assertTheLogHasNoKey(BuiltService service, TestObjectStore server)
            throws Exception {
        service.askToStop();
        service.exitCode();
        assertFalse(service.allOutput().contains(server.secret()), "the key is in the log");
    }

    private static boolean has(BuiltService service, String event) {
        return service.outputNow().contains("\"event\":\"" + event + "\"");
    }

    private static void waitUntil(BooleanSupplier isTrue, BuiltService service) throws Exception {
        Instant end = Instant.now().plus(LIMIT);
        while (!isTrue.getAsBoolean()) {
            assertTrue(Instant.now().isBefore(end), service.allOutput());
            Thread.sleep(200);
        }
    }
}
