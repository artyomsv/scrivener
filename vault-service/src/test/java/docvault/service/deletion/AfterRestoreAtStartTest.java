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
import docvault.service.storage.S3DeleteList;
import docvault.service.storage.S3ObjectStore;
import docvault.service.storage.TestObjectStore;
import docvault.service.storage.dao.InstallationDao;
import io.vertx.core.json.JsonObject;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * T-OPS-21: the built service and the built command with a real storage, after a restore
 * (docs/spec/09, section 21). PlanOfRestoreTest has the other ways.
 */
@Covers({"NFR-54", "NFR-55"})
class AfterRestoreAtStartTest {

    /** The pause of DeletionRun is 60 seconds. */
    private static final Duration LIMIT = Duration.ofMinutes(2);

    private static final byte[] FILE = {1};

    private final TestCertificate certificate = new TestCertificate();

    private Map<String, String> environment;
    private String ready;
    private HttpClient client;

    @AfterEach
    void deleteFiles() {
        certificate.stop();
    }

    /** The one way has all steps, because each start costs time. */
    @Test
    void theServiceIsReadyOnlyAfterTheYesAndTheDeletion() throws Exception {
        try (OwnDatabase database = new OwnDatabase();
                TestObjectStore server = TestObjectStore.start();
                S3ObjectStore files = server.open(TestObjectStore.VAULT);
                S3DeleteList list = server.openList();
                TestDeletions test = new TestDeletions(new OneConnection(database.pools(), 2))) {
            prepare(database, server);
            server.mark(test.users.asWorker(tx -> new InstallationDao().read(tx)).id());
            String user = test.users.add();
            Rows gone = upload(test, files, user);
            Rows stays = upload(test, files, user);
            list.add(LocalDate.of(1970, 1, 1), UUID.randomUUID(), entry(test, user, gone));
            // What after-restore.sql does. AfterRestoreTest has the script.
            database.askForAll("UPDATE ops.installation SET restored_at = now()");

            try (BuiltService service = BuiltService.start(environment)) {
                waitFor(service, "\"failureCode\":\"not_confirmed\"");
                service.waitFor(client, ready, 503);
                confirm();
                waitFor(service, "after_restore_planned");
                service.waitFor(client, ready, 200);
                waitFor(service, "after_restore_ended");
                assertFalse(service.allOutput().contains(user));
            }
            assertEquals("1 1 4 1 0", test.counts(user));
            assertEquals(1, server.names(TestObjectStore.VAULT, "o/").size());
            files.open(stays.name(), FILE.length).close();

            try (BuiltService service = BuiltService.start(environment)) {
                service.waitFor(client, ready, 200);
                assertFalse(service.allOutput().contains("after_restore"), service.allOutput());
            }
        }
    }

    private void prepare(OwnDatabase database, TestObjectStore server) throws IOException {
        String port = Integer.toString(BuiltService.freePort());
        environment = BuiltService.environment(certificate.start(), database.pools());
        environment.putAll(server.environment());
        environment.put("QUARKUS_MANAGEMENT_PORT", port);
        ready = "https://localhost:" + port + "/q/health/ready";
        client = TestCertificate.clientFor(certificate.certificate());
    }

    private static Rows upload(TestDeletions test, S3ObjectStore files, String user) {
        Rows upload = test.upload(user, 1);
        files.put(upload.name(), FILE.length, new ByteArrayInputStream(FILE));
        return upload;
    }

    private static byte[] entry(TestDeletions test, String user, Rows upload) {
        return RestoredPlan.entry(DeletionTarget.UPLOAD)
                .put("vaultId", test.users.load(user).id().value().toString())
                .put("targetId", upload.upload().value().toString())
                .encode()
                .getBytes(StandardCharsets.UTF_8);
    }

    /** The two runs of a person, while the service waits. */
    private void confirm() throws Exception {
        List<String> seen = command();
        JsonObject last = new JsonObject(seen.getLast());
        assertEquals(1, last.getInteger("count"));
        assertEquals(1, new JsonObject(seen.get(seen.size() - 2)).getInteger("withTarget"));
        List<String> done = command("--real", last.getString("listHash"));
        assertTrue(done.getLast().contains("delete_list_confirmed"), done::toString);
    }

    /** Gives its lines of the log. */
    private List<String> command(String... words) throws Exception {
        String[] command = new String[words.length + 1];
        command[0] = "confirm-delete-list";
        System.arraycopy(words, 0, command, 1, words.length);
        try (BuiltService run = BuiltService.start(environment, command)) {
            assertEquals(0, run.exitCode(), run.allOutput());
            return run.output().lines().filter(line -> line.contains("delete_list_")).toList();
        }
    }

    private static void waitFor(BuiltService service, String text) throws Exception {
        Instant end = Instant.now().plus(LIMIT);
        while (!service.outputNow().contains(text)) {
            assertTrue(Instant.now().isBefore(end), service.allOutput());
            Thread.sleep(200);
        }
    }
}
