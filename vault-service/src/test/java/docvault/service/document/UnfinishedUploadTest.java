package docvault.service.document;

import static docvault.service.document.UploadCall.answer;
import static docvault.service.document.UploadCall.assertRefused;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.account.TestUsers;
import docvault.service.db.Binder;
import docvault.service.db.PoolSettings;
import docvault.service.db.RowLocks;
import docvault.service.db.Sql;
import docvault.service.db.Tx;
import docvault.service.deletion.DeletionRound;
import docvault.service.deletion.DeletionSteps;
import docvault.service.ops.TestCertificate;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.storage.ObjectName;
import docvault.service.storage.StoreFault;
import docvault.service.storage.TestStorage;
import docvault.service.vault.TestUnlock;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.net.http.HttpResponse;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** L18, the whole way: the announcement over HTTP, an hour that passes, and a deletion round. */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-20", "FR-32", "NFR-55"})
class UnfinishedUploadTest {

    private static final String GONE = "gone, 0, DONE";

    private static TestUsers users;

    @Inject Sql sql;
    @Inject DeletionSteps steps;
    @Inject OpenVaults vaults;
    @Inject TestStorage storage;

    private String sub;
    private UploadCall browser;

    @BeforeAll
    static void connectToTheDatabase() {
        users = new TestUsers();
    }

    @AfterAll
    static void deleteTheUsers() {
        users.close();
    }

    @BeforeEach
    void openTheVault() throws Exception {
        sub = users.add();
        browser = new UploadCall(TestUnlock.openNew(users, sub));
    }

    @AfterEach
    void closeTheVaults() {
        storage.memory.faultOfWrite = Optional.empty();
        TestPlaces.free(vaults);
    }

    @Test
    void anUploadWithoutContentIsGoneAfterAnHour() throws Exception {
        String id = browser.announced(9);

        afterMinutes(59);
        assertEquals("v1, 0, PLANNED", state(id));

        afterMinutes(1);
        assertEquals(GONE, state(id));
        assertRefused(404, "not_found", browser.put(id, UploadRows.content()));
    }

    @Test
    void aBrokenStreamLeavesNoFile() throws Exception {
        String id = browser.announced(9);
        storage.memory.faultOfWrite = Optional.of(StoreFault.UNREACHABLE);
        assertRefused(503, "service_unavailable", browser.put(id, UploadRows.content()));
        storage.memory.faultOfWrite = Optional.empty();
        assertEquals("v1, 0, PLANNED, DELETE_PENDING", state(id));

        afterMinutes(60);

        assertEquals(GONE, state(id));
    }

    /** S3 finishes the file after the deletion of the upload, and that one must not miss it. */
    @Test
    void aFileThatComesLateGoesWithThePlannedDeletion() throws Exception {
        String id = browser.announced(9);
        afterMinutes(45);
        failToWrite(id);

        afterMinutes(15);

        assertALateFileGoes(id, "");
    }

    /** The next try has a wrong type, and this deletes the upload at once. */
    @Test
    void aFileThatComesLateGoesWithTheRefusedUpload() throws Exception {
        String id = browser.announced(9);
        failToWrite(id);
        assertRefused(422, "file_type_refused", browser.put(id, new byte[9]));

        afterMinutes(0);

        assertALateFileGoes(id, "CANCELLED+");
    }

    /** A key change holds the vault. The deletion waits for it before it holds the upload. */
    @Test
    void theDeletionOfARefusedUploadWaitsForTheVault() throws Exception {
        String id = browser.announced(9);
        HttpResponse<String> answer;
        try (ExecutorService thread = Executors.newSingleThreadExecutor()) {
            Future<HttpResponse<String>> sent =
                    users.asUser(
                            sub,
                            tx -> {
                                lock(tx, "vault.vault FOR NO KEY UPDATE");
                                lock(tx, "vault.data_key FOR UPDATE");
                                Future<HttpResponse<String>> request =
                                        thread.submit(() -> browser.put(id, new byte[9]));
                                RowLocks.untilOneWaits();
                                lock(tx, "vault.upload FOR UPDATE NOWAIT");
                                return request;
                            });
            answer = sent.get();
        }

        assertRefused(422, "file_type_refused", answer);
        assertEquals("gone, 0, CANCELLED+RUNNING", state(id));
    }

    private static void lock(Tx tx, String rows) {
        assertFalse(
                tx.list("SELECT id::text FROM " + rows, Binder.NONE, row -> row.getString(1))
                        .isEmpty());
    }

    /** The transaction that stores the file also cancels its deletion. */
    @Test
    void aFinishedUploadStays() throws Exception {
        String id = browser.announced(9);
        answer(200, browser.put(id, UploadRows.content()));

        afterMinutes(60);

        assertEquals("v2, 1, CANCELLED, STORED", state(id));
    }

    private void failToWrite(String id) throws Exception {
        storage.memory.faultOfWrite = Optional.of(StoreFault.UNREACHABLE);
        assertRefused(503, "service_unavailable", browser.put(id, UploadRows.content()));
        storage.memory.faultOfWrite = Optional.empty();
    }

    /**
     * A round has come, and the upload is gone. The row of its file waits.
     *
     * @param planned the state of the planned deletion when another one took its place
     */
    private void assertALateFileGoes(String id, String planned) {
        assertEquals("gone, 0, " + planned + "RUNNING, DELETE_PENDING", state(id));
        ObjectName name = UploadRows.fileName(users, sub, id);
        storage.memory.files.put(name, new byte[1]);

        afterMinutes(30);

        assertEquals("gone, 0, " + planned + "DONE", state(id));
        assertFalse(storage.memory.files.containsKey(name));
    }

    private void afterMinutes(int minutes) {
        int tasks = users.asUser(sub, tx -> DeletionRound.letPass(tx, minutes));
        assertTrue(tasks > 0);
        DeletionRound.run(sql, steps);
    }

    private String state(String id) {
        return UploadRows.state(users, sub, id);
    }
}
