package docvault.service.document;

import static docvault.service.document.UploadCall.answer;
import static docvault.service.document.UploadCall.assertRefused;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.account.TestUsers;
import docvault.service.db.PoolSettings;
import docvault.service.document.DocumentRows.Ids;
import docvault.service.document.UploadContentV1.ReadingState;
import docvault.service.document.dao.DocumentDao;
import docvault.service.ops.TestCertificate;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.vault.LockedRecords;
import docvault.service.vault.TestUnlock;
import docvault.service.vault.dao.TestVaults;
import docvault.service.vault.dao.VaultRef;
import docvault.service.web.ChangesCall;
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
import org.junit.jupiter.params.provider.ValueSource;

/** A person gives a document another name (docs/spec/03, section 10). */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-35", "NFR-01"})
class DocumentChangeTest {

    private static final String KEY_VERSIONS =
            "SELECT version::text FROM vault.data_key WHERE record_type = 'document'";

    private static TestUsers users;

    @Inject OpenVaults vaults;
    @Inject LockedRecords records;

    private String sub;
    private ReadCall browser;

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
        browser = new ReadCall(TestUnlock.openNew(users, sub));
    }

    @AfterEach
    void closeTheVaults() {
        TestPlaces.free(vaults);
    }

    /** The name has a space at each end, and its last letter comes in two parts. */
    @Test
    void theAnswerIsTheDocumentWithItsNewName() throws Exception {
        Ids ids = users.asUser(sub, DocumentRows::add);
        JsonObject before = answer(200, browser.document(ids.document()));
        ChangesCall poll = ChangesCall.startedBy(browser.browser());

        JsonObject changed = answer(200, change(ids, 1, " TEST-a\u0308 "));

        assertEquals(before.copy().put("version", 2).put("name", "TEST-\u00e4"), changed);
        assertEquals(changed, answer(200, browser.document(ids.document())));
        assertTrue(contentOf(ids).namedByPerson());
        assertEquals(List.of("2"), keyVersions());
        assertEquals(List.of("document " + ids.document() + " 2"), poll.nextItems());
    }

    /** The first change gives another name, and the second one gives the old name back. */
    @Test
    void allOtherFieldsStay() throws Exception {
        UUID person = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        Ids ids =
                users.asUser(
                        sub,
                        tx -> {
                            UUID upload =
                                    DocumentRows.addUpload(tx, "TEST-letter", ReadingState.READ);
                            return new Ids(
                                    upload,
                                    DocumentRows.addDocument(
                                            tx,
                                            upload,
                                            ReadDocumentsTest.everyField(upload, person, other)));
                        });
        DocumentContentV1 before = contentOf(ids);

        answer(200, change(ids, 1, "TEST-other"));
        assertEquals("TEST-other", contentOf(ids).name());
        answer(200, change(ids, 2, before.name()));

        assertEquals(before, contentOf(ids));
        assertEquals(List.of("3"), keyVersions());
    }

    /** "Confirm" and "change" are one request, so a later reading does not touch this name. */
    @Test
    void theSameNameIsNowTheOneOfAPerson() throws Exception {
        Ids ids = users.asUser(sub, DocumentRows::add);
        assertFalse(contentOf(ids).namedByPerson());

        JsonObject changed = answer(200, change(ids, 1, DocumentRows.NAME));

        assertEquals(2, changed.getInteger("version"));
        assertTrue(contentOf(ids).namedByPerson());
    }

    /** The part of the service in "two browsers change the same record". */
    @ParameterizedTest
    @ValueSource(ints = {-1, 0, 1, 3})
    void anotherVersionIsAConflictAndChangesNothing(int version) throws Exception {
        Ids ids = users.asUser(sub, DocumentRows::add);
        answer(200, change(ids, 1, "TEST-first"));
        List<String> before = stored();
        ChangesCall poll = ChangesCall.startedBy(browser.browser());

        assertRefused(409, "version_conflict", change(ids, version, "TEST-second"));

        assertEquals(before, stored());
        assertEquals(List.of(), poll.nextItems());
    }

    /** The other user has the ID and the right version. */
    @Test
    void theDocumentOfAnotherUserIsNotFound() throws Exception {
        String other = users.add();
        TestUnlock.openNew(users, other);
        Ids ids = users.asUser(other, DocumentRows::add);
        List<String> before = users.asUser(other, DocumentRows::stored);

        assertRefused(404, "not_found", change(ids, 1, "TEST-new"));

        assertEquals(before, users.asUser(other, DocumentRows::stored));
    }

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {
                "{\"name\": \"CANARY-a\"}|version|required",
                "{\"version\": 1}|name|required",
                "{\"version\": 1, \"name\": null}|name|required",
                "{\"version\": 1, \"name\": \" \"}|name|required",
                "{\"version\": 1, \"name\": \"CANARY-\\u0000\"}|name|wrong_format"
            })
    void aWrongFieldIsRefused(String body, String field, String code) throws Exception {
        assertFieldRefused(body, field, code);
    }

    @Test
    void aNameHasAtMost200Characters() throws Exception {
        String most = "TEST-" + "\ud83d\udcc4".repeat(195);
        assertFieldRefused(body(1, most + "a"), "name", "too_long");
        Ids ids = users.asUser(sub, DocumentRows::add);

        assertEquals(most, answer(200, change(ids, 1, most)).getString("name"));
    }

    private void assertFieldRefused(String body, String field, String code) throws Exception {
        Ids ids = users.asUser(sub, DocumentRows::add);
        List<String> before = stored();

        JsonObject refused =
                assertRefused(400, "invalid_field", browser.change(ids.document(), body));

        assertEquals(
                "[{\"name\":\"%s\",\"code\":\"%s\"}]".formatted(field, code),
                refused.getJsonArray("fields").encode());
        assertEquals(before, stored());
    }

    /** They come with their marks. Until then nobody takes them for stored. */
    @ParameterizedTest
    @ValueSource(strings = {"documentTypeId", "year", "personId", "issuer"})
    void whatIsNotBuiltYetIsRefused(String field) throws Exception {
        Ids ids = users.asUser(sub, DocumentRows::add);
        List<String> before = stored();
        String body = new JsonObject(body(1, "CANARY-new")).putNull(field).encode();

        assertRefused(400, "malformed_request", browser.change(ids.document(), body));

        assertEquals(before, stored());
    }

    private HttpResponse<String> change(Ids ids, int version, String name) throws Exception {
        return browser.change(ids.document(), body(version, name));
    }

    private static String body(int version, String name) {
        return new JsonObject().put("version", version).put("name", name).encode();
    }

    private List<String> stored() {
        return users.asUser(sub, DocumentRows::stored);
    }

    private List<String> keyVersions() {
        return FilledVault.rows(users, sub, KEY_VERSIONS);
    }

    private DocumentContentV1 contentOf(Ids ids) {
        VaultRef vault = users.asUser(sub, TestVaults::mine);
        return vaults.withVault(
                vault.id(),
                (tx, ref, open) ->
                        records.openBelow(
                                open,
                                new DocumentFormat(),
                                new DocumentDao()
                                        .one(tx, ref, new DocumentId(ids.document()))
                                        .orElseThrow()
                                        .record(),
                                ids.upload()));
    }
}
