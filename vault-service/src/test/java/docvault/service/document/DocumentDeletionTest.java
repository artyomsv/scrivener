package docvault.service.document;

import static docvault.service.document.UploadCall.assertRefused;
import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.service.account.TestUsers;
import docvault.service.db.Binder;
import docvault.service.db.PoolSettings;
import docvault.service.db.Sql;
import docvault.service.deletion.DeletionRound;
import docvault.service.deletion.DeletionSteps;
import docvault.service.deletion.TestRowsGone;
import docvault.service.document.UploadContentV1.ReadingState;
import docvault.service.ops.TestCertificate;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.storage.TestStorage;
import docvault.service.vault.TestUnlock;
import docvault.service.web.ChangesCall;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * A person deletes a document or an upload over HTTP (docs/spec/05, section 19.2). The test of part
 * 10 also names a year, a split part and the search. It stays open until they are here.
 */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-10", "FR-32"})
class DocumentDeletionTest {

    private static final String STORED = "v2, 1, CANCELLED, STORED";
    private static final String GONE = "gone, 0, CANCELLED+RUNNING, DELETE_PENDING";

    /** The deleted documents in the access log of this user. */
    private static final String LOG =
            """
            SELECT action || ' ' || record_id FROM audit.access_log
             WHERE action = 'DOCUMENT_DELETED'
               AND log_user_id = (SELECT log_user_id FROM vault.app_user
                                   WHERE sub = current_setting('docvault.sub'))
            """;

    /** Each kind has its own entry in the delete list. */
    private static final String KINDS =
            "SELECT target_type FROM vault.deletion_task WHERE state = 'RUNNING' ORDER BY 1";

    private static final String KEYS =
            "SELECT count(*) FROM vault.data_key"
                    + " WHERE record_type IN ('upload', 'document', 'stored_object')";

    private static TestUsers users;

    @Inject Sql sql;
    @Inject DeletionSteps steps;
    @Inject OpenVaults vaults;
    @Inject TestStorage storage;
    @Inject TestRowsGone gone;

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
        gone.round = () -> {};
        TestPlaces.free(vaults);
    }

    @Test
    void theLastDocumentTakesTheUploadAndItsFileAlong() throws Exception {
        String upload = browser.stored();
        String document = documentOf(upload);
        int wakeUps = gone.wakeUps.get();

        assertGone(browser.deleteDocument(document, 1, true));

        assertEquals(GONE, state(upload));
        assertEquals("gone, 0, RUNNING", state(document));
        assertEquals(List.of("DOCUMENT", "UPLOAD"), texts(KINDS));
        assertEquals(0, keys());
        assertEquals(List.of("DOCUMENT_DELETED " + document), log());
        assertEquals(wakeUps + 1, gone.wakeUps.get());
        assertRefused(404, "not_found", browser.deleteDocument(document, 1, true));

        DeletionRound.run(sql, steps);

        assertEquals("gone, 0, CANCELLED+DONE", state(upload));
        assertEquals("gone, 0, DONE", state(document));
    }

    @Test
    void anotherDocumentKeepsTheUpload() throws Exception {
        String upload = browser.stored();
        String first = documentOf(upload);
        String second = addDocument(upload);
        int before = keys();

        assertGone(browser.deleteDocument(first, 1, false));

        assertEquals(STORED, state(upload));
        assertEquals("gone, 0, RUNNING", state(first));
        assertEquals(before - 1, keys());
        // This dialog is still open. It said that the scan stays, and now the scan would go.
        assertRefused(409, "version_conflict", browser.deleteDocument(second, 1, false));
        assertEquals(STORED, state(upload));
        assertGone(browser.deleteDocument(second, 1, true));
        assertEquals(GONE, state(upload));
        assertEquals(
                List.of("DOCUMENT_DELETED " + first, "DOCUMENT_DELETED " + second).stream()
                        .sorted()
                        .toList(),
                log());
    }

    @Test
    void anUploadGoesWithAllItsDocuments() throws Exception {
        String upload = browser.stored();
        List<String> documents = List.of(documentOf(upload), addDocument(upload));
        int wakeUps = gone.wakeUps.get();

        assertGone(browser.deleteUpload(upload, 2, 2));

        assertEquals(GONE, state(upload));
        assertEquals(List.of("UPLOAD"), texts(KINDS));
        assertEquals(0, keys());
        assertEquals(
                documents.stream().map(id -> "DOCUMENT_DELETED " + id).sorted().toList(), log());
        assertEquals(wakeUps + 1, gone.wakeUps.get());
        assertRefused(404, "not_found", browser.deleteUpload(upload, 2, 2));
    }

    /** It never was a document of the person, so the log says nothing. */
    @Test
    void anUploadWithoutContentGoesWithoutALine() throws Exception {
        String upload = browser.announced(9);

        assertGone(browser.deleteUpload(upload, 1, 0));

        assertEquals("gone, 0, CANCELLED+RUNNING", state(upload));
        assertEquals(List.of(), log());
        assertRefused(404, "not_found", browser.put(upload, UploadRows.content()));
    }

    /** The person has no other way to get rid of a record that nobody can open. */
    @Test
    void aDamagedRecordCanBeDeleted() throws Exception {
        String upload = browser.stored();
        String document = documentOf(upload);
        change("DELETE FROM vault.data_key WHERE record_id", document);
        String second = browser.stored();
        change("UPDATE vault.upload SET locked_content = '\\x01' WHERE id", second);
        // The format of a newer version.
        change(
                "UPDATE vault.document SET locked_content = set_byte(locked_content, 0, 2)"
                        + " WHERE id",
                documentOf(second));

        assertGone(browser.deleteDocument(document, 1, true));
        assertGone(browser.deleteUpload(second, 2, 1));

        assertEquals(GONE, state(upload));
        assertEquals(GONE, state(second));
        assertEquals(0, keys());
    }

    /** A file with a virus can only be deleted. */
    @Test
    void aBlockedUploadCanBeDeleted() throws Exception {
        String upload =
                users.asUser(sub, tx -> UploadRows.add(tx, ReadingState.BLOCKED).value())
                        .toString();
        String document = addDocument(upload);

        assertGone(browser.deleteUpload(upload, 1, 1));

        assertEquals("gone, 0, RUNNING", state(upload));
        assertEquals(List.of("DOCUMENT_DELETED " + document), log());
    }

    /** Else the round that starts at once finds no task, and the file waits for the next one. */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void theWakeUpComesAfterTheEndOfTheTransaction(boolean isUpload) throws Exception {
        String upload = browser.stored();
        String document = documentOf(upload);
        List<String> seen = new CopyOnWriteArrayList<>();
        gone.round = () -> seen.add(state(upload));

        assertGone(
                isUpload
                        ? browser.deleteUpload(upload, 2, 1)
                        : browser.deleteDocument(document, 1, true));

        assertEquals(List.of(GONE), seen);
    }

    @Test
    void aRunningStreamStoresNothingAfterTheDeletion() throws Exception {
        String upload = browser.announced(9);
        AtomicReference<HttpResponse<String>> deleted = new AtomicReference<>();
        storage.memory.afterPut =
                name -> {
                    storage.memory.afterPut = next -> {};
                    deleted.set(deleteNow(upload));
                };

        assertRefused(409, "state_conflict", browser.put(upload, UploadRows.content()));

        assertGone(deleted.get());
        assertEquals(GONE, state(upload));
        assertEquals(0, keys());
    }

    @Test
    void theOtherBrowsersHearOfEachRecordThatGoes() throws Exception {
        String upload = browser.stored();
        String document = documentOf(upload);
        ChangesCall poll = ChangesCall.startedBy(browser.browser());

        assertGone(browser.deleteDocument(document, 1, true));

        assertEquals(
                List.of("document " + document + " 1", "upload " + upload + " 2"),
                poll.nextItems().stream().sorted().toList());
    }

    static void assertGone(HttpResponse<String> answer) {
        assertEquals(204, answer.statusCode(), answer::body);
        assertEquals("", answer.body());
    }

    private String documentOf(String upload) {
        return UploadRows.documentOf(users, sub, upload);
    }

    private String addDocument(String upload) {
        return UploadRows.addDocument(users, sub, upload);
    }

    private HttpResponse<String> deleteNow(String upload) {
        try {
            return browser.deleteUpload(upload, 1, 0);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private void change(String sql, String id) {
        int changed = users.asUser(sub, tx -> tx.update(sql + " = '" + id + "'", Binder.NONE));
        assertEquals(1, changed);
    }

    private int keys() {
        return Integer.parseInt(texts(KEYS).getFirst());
    }

    private List<String> log() {
        return texts(LOG).stream().sorted().toList();
    }

    private List<String> texts(String question) {
        return users.asUser(sub, tx -> tx.list(question, Binder.NONE, row -> row.getString(1)));
    }

    private String state(String id) {
        return UploadRows.state(users, sub, id);
    }
}
