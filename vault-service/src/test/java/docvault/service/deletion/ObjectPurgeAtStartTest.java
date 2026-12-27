package docvault.service.deletion;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.OneConnection;
import docvault.service.db.OwnDatabase;
import docvault.service.document.TestUploads;
import docvault.service.document.TestUploads.Rows;
import docvault.service.ops.BuiltService;
import docvault.service.ops.TestCertificate;
import docvault.service.storage.ObjectName;
import docvault.service.storage.S3DeleteList;
import docvault.service.storage.S3ObjectStore;
import docvault.service.storage.TestObjectStore;
import docvault.service.storage.dao.InstallationDao;
import java.io.ByteArrayInputStream;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * The built service does the daily work at its start, with the real rights of its database role and
 * of its key for S3. In the tests of Quarkus the thread of ObjectPurge is off.
 */
@Covers({"NFR-55", "NFR-58"})
class ObjectPurgeAtStartTest {

    private static final Duration LIMIT = Duration.ofMinutes(1);

    private static final byte[] FILE = {1};

    private final TestCertificate certificate = new TestCertificate();

    @AfterEach
    void deleteFiles() {
        certificate.stop();
    }

    @Test
    void theServiceDeletesOldFilesByItself() throws Exception {
        try (OwnDatabase database = new OwnDatabase();
                TestObjectStore server = TestObjectStore.start();
                S3ObjectStore files = server.open(TestObjectStore.VAULT);
                S3DeleteList list = server.openList();
                TestDeletions test = new TestDeletions(new OneConnection(database.pools(), 2))) {
            String user = test.users.add();
            Rows old = TestUploads.addUnfinished(test.users, user, 121);
            Rows young = TestUploads.addUnfinished(test.users, user, 90);
            for (Rows upload : List.of(old, young)) {
                files.put(upload.name(), FILE.length, new ByteArrayInputStream(FILE));
            }
            // No row names it. The service says so and leaves it there.
            ObjectName unknown = ObjectName.random();
            files.put(unknown, FILE.length, new ByteArrayInputStream(FILE));
            LocalDate today = LocalDate.now(ZoneOffset.UTC);
            UUID kept = UUID.randomUUID();
            list.add(today.minusDays(62), UUID.randomUUID(), FILE);
            list.add(today.minusDays(50), kept, FILE);
            // As after the first start. A bucket with a file and no marker needs a person.
            server.mark(test.users.asWorker(tx -> new InstallationDao().read(tx)).id());
            Map<String, String> environment =
                    BuiltService.environment(certificate.start(), database.pools());
            environment.putAll(server.environment());
            // With the defaults, 1 hour and 40 days, the younger file and entry would go too.
            environment.put("DOCVAULT_UPLOAD_UNFINISHED", "2h");
            environment.put("DOCVAULT_RETENTION_DELETE_LIST", "60d");

            try (BuiltService service = BuiltService.start(environment)) {
                waitFor(service, "object_purge_ended");
                waitFor(service, "object_garbage_stopped");
                assertTrue(
                        service.outputNow()
                                .contains(
                                        "\"files\":2,\"withoutRow\":1,\"due\":0,\"otherKeys\":0,"
                                                + "\"failureCode\":\"no_rows\""),
                        service.allOutput());
                assertEquals("2 0 2 1 0", test.counts(user));
                assertEquals(
                        Set.of("o/" + young.name(), "o/" + unknown),
                        Set.copyOf(server.names(TestObjectStore.VAULT, "o/")));
                assertEquals(
                        List.of("deleted/" + today.minusDays(50) + "/" + kept + ".json"),
                        server.names(TestObjectStore.CONTROL, "deleted/"));
                assertFalse(
                        service.outputNow().contains("object_purge_failed"), service.allOutput());
            }
        }
    }

    private static void waitFor(BuiltService service, String event) throws Exception {
        Instant end = Instant.now().plus(LIMIT);
        while (!service.outputNow().contains("\"event\":\"" + event + "\"")) {
            assertTrue(Instant.now().isBefore(end), service.allOutput());
            Thread.sleep(200);
        }
    }
}
