package docvault.service.document;

import static docvault.service.document.DocumentDeletionTest.assertGone;
import static docvault.service.document.UploadCall.assertRefused;
import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.service.account.TestUsers;
import docvault.service.db.PoolSettings;
import docvault.service.db.Tx;
import docvault.service.deletion.TestRowsGone;
import docvault.service.ops.TestCertificate;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.vault.TestUnlock;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonObject;
import jakarta.inject.Inject;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** What the person saw decides about a deletion (docs/spec/03, section 6). */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-10", "FR-32"})
class SeenDeletionTest {

    private static final String STORED = "v2, 1, CANCELLED, STORED";
    private static final String GONE = "gone, 0, CANCELLED+RUNNING, DELETE_PENDING";

    private static TestUsers users;

    @Inject OpenVaults vaults;
    @Inject TestDocumentUses uses;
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
        uses.frozen.clear();
        TestPlaces.free(vaults);
    }

    @Test
    void nothingGoesWhenThePersonSawSomethingElse() throws Exception {
        String upload = browser.stored();
        String document = documentOf(upload);
        int wakeUps = gone.wakeUps.get();

        assertRefused(409, "version_conflict", browser.deleteDocument(document, 2, true));
        assertRefused(409, "version_conflict", browser.deleteDocument(document, 1, false));
        assertRefused(409, "version_conflict", browser.deleteUpload(upload, 1, 1));
        assertRefused(409, "version_conflict", browser.deleteUpload(upload, 2, 0));

        assertEquals(STORED, state(upload));
        assertEquals(wakeUps, gone.wakeUps.get());
    }

    @ParameterizedTest
    @CsvSource(
            textBlock =
                    """
                    documents, '',                           version required last required
                    documents, ?version=1,                   last required
                    documents, ?last=true,                   version required
                    documents, ?version=-1&last=true,        version wrong_format
                    documents, ?version=9999999999&last=1,   version wrong_format last not_allowed
                    documents, ?version=1&last=true&confirm=yes, confirm not_allowed
                    uploads,   '',                           version required documents required
                    uploads,   ?version=1&documents=all,     documents wrong_format
                    uploads,   ?version=x&documents=0,       version wrong_format
                    """)
    void aQueryWithAFaultIsRefused(String records, String query, String faults) throws Exception {
        String path = "/api/" + records + "/" + UUID.randomUUID() + query;

        JsonObject refused = assertRefused(400, "invalid_field", browser.delete(path));

        List<String> found =
                refused.getJsonArray("fields").stream()
                        .map(JsonObject.class::cast)
                        .map(field -> field.getString("name") + " " + field.getString("code"))
                        .toList();
        assertEquals(faults, String.join(" ", found));
    }

    @Test
    void aFrozenReturnNeedsASecondAnswer() throws Exception {
        String upload = browser.stored();
        String document = documentOf(upload);
        String second = browser.stored();
        uses.frozen.add(UUID.fromString(document));
        uses.frozen.add(UUID.fromString(documentOf(second)));

        assertRefused(409, "used_in_frozen_return", browser.deleteDocument(document, 1, true));
        assertRefused(409, "used_in_frozen_return", browser.deleteUpload(second, 2, 1));
        assertEquals(STORED, state(upload));
        assertEquals(STORED, state(second));
        // The confirmation is no permission to delete something that the person did not see.
        String confirmed = "/api/documents/" + document + "?confirm=frozen&last=true&version=";
        assertRefused(409, "version_conflict", browser.delete(confirmed + 2));

        assertGone(browser.delete(confirmed + 1));
        assertGone(
                browser.delete(
                        UploadCall.PATH + "/" + second + "?version=2&documents=1&confirm=frozen"));

        assertEquals(GONE, state(upload));
        assertEquals(GONE, state(second));
    }

    /** Both waited for the vault, and both said that the scan stays. */
    @Test
    void ofTwoDeletionsAtTheSameTimeTheSecondSeesTheFirst() throws Exception {
        String upload = browser.stored();
        String first = documentOf(upload);
        String second = addDocument(upload);

        List<HttpResponse<String>> answers =
                HeldVault.send(
                        users,
                        sub,
                        tx -> 0,
                        List.of(
                                () -> browser.deleteDocument(first, 1, false),
                                () -> browser.deleteDocument(second, 1, false)));

        assertEquals(
                List.of(204, 409),
                answers.stream().map(HttpResponse::statusCode).sorted().toList());
        assertEquals(STORED, state(upload));
    }

    /** The person never saw it, so it must not go with the upload. */
    @Test
    void aDocumentThatCameDuringTheWaitKeepsTheUpload() throws Exception {
        String upload = browser.stored();
        UploadId id = new UploadId(UUID.fromString(upload));

        List<HttpResponse<String>> answers =
                HeldVault.send(
                        users,
                        sub,
                        tx -> UploadRows.addDocument(tx, id),
                        List.of(() -> browser.deleteUpload(upload, 2, 1)));

        assertRefused(409, "version_conflict", answers.getFirst());
        assertEquals("v2, 2, CANCELLED, STORED", state(upload));
    }

    /**
     * The dialog showed the document of before. The deletion looked at it while it waited for the
     * vault, and that look is too early: only after the wait it sees what is there.
     */
    @Test
    void aDocumentThatChangedDuringTheWaitStays() throws Exception {
        String upload = browser.stored();
        String document = documentOf(upload);
        int wakeUps = gone.wakeUps.get();

        List<HttpResponse<String>> answers =
                HeldVault.send(
                        users,
                        sub,
                        tx -> writeTheNextVersion(tx, document),
                        List.of(() -> browser.deleteDocument(document, 1, true)));

        assertRefused(409, "version_conflict", answers.getFirst());
        assertEquals(STORED, state(upload));
        assertEquals(wakeUps, gone.wakeUps.get());
        // The person reads it again, and then it goes.
        assertGone(browser.deleteDocument(document, 2, true));
    }

    /** What a new name does to the row, in a transaction that holds the vault. */
    private static int writeTheNextVersion(Tx tx, String document) {
        int changed =
                tx.update(
                        "UPDATE vault.document SET version = version + 1 WHERE id = ?::uuid",
                        statement -> statement.setString(1, document));
        assertEquals(1, changed);
        return changed;
    }

    /** Both wait for the vault. The one that comes second sees what the first one did. */
    @Test
    void ofANewNameAndADeletionAtTheSameTimeOnlyOneIsDone() throws Exception {
        String upload = browser.stored();
        String document = documentOf(upload);
        ReadCall reader = new ReadCall(browser.browser());
        String named = new JsonObject().put("version", 1).put("name", "TEST-new").encode();

        List<HttpResponse<String>> answers =
                HeldVault.send(
                        users,
                        sub,
                        tx -> 0,
                        List.of(
                                () -> reader.change(UUID.fromString(document), named),
                                () -> browser.deleteDocument(document, 1, true)));

        if (answers.getFirst().statusCode() == 200) {
            assertRefused(409, "version_conflict", answers.getLast());
            assertEquals(STORED, state(upload));
        } else {
            assertRefused(404, "not_found", answers.getFirst());
            assertGone(answers.getLast());
            assertEquals(GONE, state(upload));
        }
    }

    @Test
    void afterANewVaultKeyThePersonUnlocksFirst() throws Exception {
        String upload = browser.stored();
        String document = documentOf(upload);

        List<HttpResponse<String>> answers =
                HeldVault.send(
                        users,
                        sub,
                        HeldVault::changeTheKey,
                        List.of(
                                () -> browser.deleteDocument(document, 1, true),
                                () -> browser.deleteUpload(upload, 2, 1)));

        for (HttpResponse<String> refused : answers) {
            assertRefused(423, "vault_locked", refused);
        }
        assertEquals(STORED, state(upload));
    }

    private String documentOf(String upload) {
        return UploadRows.documentOf(users, sub, upload);
    }

    private String addDocument(String upload) {
        return UploadRows.addDocument(users, sub, upload);
    }

    private String state(String id) {
        return UploadRows.state(users, sub, id);
    }
}
