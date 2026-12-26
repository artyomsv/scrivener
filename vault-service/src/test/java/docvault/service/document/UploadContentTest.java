package docvault.service.document;

import static docvault.service.document.UploadCall.answer;
import static docvault.service.document.UploadCall.assertRefused;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.account.TestUsers;
import docvault.service.db.PoolSettings;
import docvault.service.deletion.DeletionTarget;
import docvault.service.deletion.Deletions;
import docvault.service.ops.TestCertificate;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.storage.StoreFault;
import docvault.service.storage.TestStorage;
import docvault.service.vault.TestUnlock;
import docvault.service.vault.dao.TestVaults;
import docvault.service.vault.dao.VaultRef;
import docvault.service.web.ChangesCall;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonObject;
import jakarta.inject.Inject;
import java.io.ByteArrayInputStream;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** PUT .../content: the good way, and each event of the table in docs/spec/05, section 3.4. */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-20", "FR-21", "FR-32"})
class UploadContentTest {

    private static final String WAITS = "v1, 0, PLANNED";
    private static final String WAITS_AGAIN = "v1, 0, PLANNED, DELETE_PENDING";
    private static final String STORED = "v2, 1, CANCELLED, STORED";

    private static final String LOG =
            """
            SELECT action FROM audit.access_log
             WHERE record_id = ? AND log_user_id = (SELECT log_user_id FROM vault.app_user
                                                     WHERE sub = current_setting('docvault.sub'))
            """;

    @Inject RowDeletion rows;
    @Inject Deletions deletions;

    private static TestUsers users;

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
        storage.memory.afterPut = name -> {};
        storage.memory.fault = Optional.empty();
        storage.memory.faultOfWrite = Optional.empty();
        TestPlaces.free(vaults);
    }

    @Test
    void aFileIsStoredWithOneDocument() throws Exception {
        String id = browser.announced(UploadRows.content().length);
        assertEquals(WAITS, state(id));

        JsonObject stored = answer(200, browser.put(id, UploadRows.content()));

        assertEquals(id, stored.getString("id"));
        assertEquals(2, stored.getInteger("version"));
        assertEquals("STORED", stored.getString("readingState"));
        assertEquals(1, stored.getJsonArray("documentIds").size());
        assertEquals(STORED, state(id));
        assertEquals(
                List.of("UPLOAD_STORED"),
                users.asUser(
                        sub,
                        tx ->
                                tx.list(
                                        LOG,
                                        statement -> statement.setObject(1, UUID.fromString(id)),
                                        row -> row.getString(1))));
    }

    @Test
    void theOtherBrowsersHearOfEachStep() throws Exception {
        ChangesCall poll = ChangesCall.startedBy(browser.browser());
        String id = browser.announced(9);
        assertEquals(List.of("upload " + id + " 1"), poll.nextItems());

        JsonObject stored = answer(200, browser.put(id, UploadRows.content()));
        String document = stored.getJsonArray("documentIds").getString(0);
        assertEquals(
                List.of("document " + document + " 1", "upload " + id + " 2"),
                poll.nextItems().stream().sorted().toList());

        String refused = browser.announced(9);
        assertEquals(List.of("upload " + refused + " 1"), poll.nextItems());
        assertRefused(422, "file_type_refused", browser.put(refused, new byte[9]));
        assertEquals(List.of("upload " + refused + " 1"), poll.nextItems());
    }

    /** Without a length, nobody knows the size of the file in S3 before its first byte. */
    @Test
    void anotherLengthThanAnnouncedIsRefusedAndTheRightOneComesInLater() throws Exception {
        byte[] content = UploadRows.content();
        String id = browser.announced(content.length);

        assertRefused(422, "size_mismatch", browser.put(id, new byte[content.length - 1]));
        assertRefused(422, "size_mismatch", browser.put(id, new byte[content.length + 1]));
        assertRefused(
                422,
                "size_mismatch",
                browser.put(
                        id, BodyPublishers.ofInputStream(() -> new ByteArrayInputStream(content))));
        assertEquals(WAITS, state(id));

        answer(200, browser.put(id, content));
        assertEquals(STORED, state(id));
    }

    @Test
    void aWrongTypeDeletesTheUploadAndSendsNothing() throws Exception {
        String id = browser.announced(9);

        assertRefused(422, "file_type_refused", browser.put(id, new byte[9]));

        assertEquals("gone, 0, CANCELLED+RUNNING", state(id));
        assertRefused(404, "not_found", browser.put(id, UploadRows.content()));
    }

    /** The browser stops, and the service sees it only at the next byte that does not come. */
    @Test
    void aBodyThatEndsTooEarlyIsPurged() throws Exception {
        String id = browser.announced(5_000);

        SlowUpload upload = new SlowUpload(browser, id, 5_000, start(2_000));
        waitFor(id, "v1, 0, PLANNED, WRITING");
        upload.close();

        waitFor(id, WAITS_AGAIN);
        answer(200, browser.put(id, start(5_000)));
        assertEquals("v2, 1, CANCELLED, DELETE_PENDING+STORED", state(id));
    }

    @Test
    void aVaultThatLocksMeanwhileTakesNoFile() throws Exception {
        String id = browser.announced(9);
        storage.memory.afterPut = name -> lockTheVault();

        assertRefused(423, "vault_locked", browser.put(id, UploadRows.content()));

        assertEquals(WAITS_AGAIN, state(id));
    }

    @Test
    void aSecondContentAfterTheEndIsRefused() throws Exception {
        String id = browser.announced(9);
        answer(200, browser.put(id, UploadRows.content()));

        assertRefused(409, "state_conflict", browser.put(id, UploadRows.content()));

        assertEquals(STORED, state(id));
    }

    @Test
    void ofTwoStreamsTheFirstEndWins() throws Exception {
        String id = browser.announced(9);
        AtomicReference<HttpResponse<String>> second = new AtomicReference<>();
        storage.memory.afterPut =
                name -> {
                    storage.memory.afterPut = next -> {};
                    second.set(put(id));
                };

        assertRefused(409, "state_conflict", browser.put(id, UploadRows.content()));

        answer(200, second.get());
        assertEquals("v2, 1, CANCELLED, DELETE_PENDING+STORED", state(id));
    }

    /** The planned deletion, or the one of the user, came before the last byte. */
    @Test
    void anUploadThatIsDeletedMeanwhileTakesNoFile() throws Exception {
        String id = browser.announced(9);
        storage.memory.afterPut =
                name ->
                        users.asUser(
                                sub,
                                tx -> {
                                    VaultRef vault = TestVaults.mine(tx);
                                    UploadId upload = new UploadId(UUID.fromString(id));
                                    rows.delete(tx, vault, upload);
                                    deletions.rowsGo(
                                            tx, vault, DeletionTarget.UPLOAD, upload.value());
                                    return true;
                                });

        assertRefused(409, "state_conflict", browser.put(id, UploadRows.content()));

        assertEquals("gone, 0, CANCELLED+RUNNING, DELETE_PENDING", state(id));
    }

    @Test
    void aFaultOfS3LeavesTheUploadForALaterTry() throws Exception {
        String id = browser.announced(9);
        storage.memory.fault = Optional.of(StoreFault.UNREACHABLE);
        assertRefused(503, "service_unavailable", browser.put(id, UploadRows.content()));
        // Nobody reads the wrong type, so it deletes nothing.
        HttpResponse<String> wrong = browser.put(id, new byte[9]);
        assertRefused(503, "service_unavailable", wrong);
        assertEquals(Optional.of("5"), wrong.headers().firstValue("Retry-After"));
        assertEquals(WAITS, state(id));

        storage.memory.fault = Optional.empty();

        answer(200, browser.put(id, UploadRows.content()));
    }

    /** The row of the file is there already, and no file. */
    @Test
    void aFaultOfS3DuringTheWriteLeavesTheUploadToo() throws Exception {
        String id = browser.announced(9);
        storage.memory.files.clear();
        storage.memory.faultOfWrite = Optional.of(StoreFault.UNREACHABLE);
        assertRefused(503, "service_unavailable", browser.put(id, UploadRows.content()));
        assertEquals(WAITS_AGAIN, state(id));
        assertEquals(0, storage.memory.files.size());
        storage.memory.faultOfWrite = Optional.empty();
        answer(200, browser.put(id, UploadRows.content()));
        assertEquals("v2, 1, CANCELLED, DELETE_PENDING+STORED", state(id));
    }

    private HttpResponse<String> put(String id) {
        try {
            return browser.put(id, UploadRows.content());
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private void lockTheVault() {
        try {
            assertEquals(204, TestUnlock.lock(browser.browser()).statusCode());
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static byte[] start(int size) {
        byte[] content = new byte[size];
        System.arraycopy(UploadRows.content(), 0, content, 0, UploadRows.content().length);
        return content;
    }

    private void waitFor(String id, String expected) throws InterruptedException {
        Instant end = Instant.now().plus(Duration.ofSeconds(20));
        while (!state(id).equals(expected)) {
            assertTrue(Instant.now().isBefore(end), () -> state(id));
            Thread.sleep(50);
        }
    }

    private String state(String id) {
        return UploadRows.state(users, sub, id);
    }
}
