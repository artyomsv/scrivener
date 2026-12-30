package docvault.service.document;

import static docvault.service.document.ReadCall.idsOf;
import static docvault.service.document.UploadCall.answer;
import static docvault.service.document.UploadCall.assertRefused;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import docvault.arch.Covers;
import docvault.pack.api.ValueState;
import docvault.service.account.TestUsers;
import docvault.service.db.PoolSettings;
import docvault.service.document.DocumentContentV1.Attribute;
import docvault.service.document.DocumentContentV1.Difference;
import docvault.service.document.DocumentContentV1.Duplicate;
import docvault.service.document.DocumentRows.Ids;
import docvault.service.document.UploadContentV1.ReadingState;
import docvault.service.ops.TestCertificate;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.vault.TestUnlock;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import jakarta.inject.Inject;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * The first form of the list, and one document alone (docs/spec/03, section 10). The filters and
 * the other orders come with the catalogue, and with them pages that a new document does not move.
 */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers("FR-35")
class ReadDocumentsTest {

    private static final String OPENED =
            """
            SELECT count(*) || ' in ' || count(DISTINCT session_id) FROM audit.access_log
             WHERE action = 'DOCUMENT_OPENED' AND record_id = ?
               AND log_user_id = (SELECT log_user_id FROM vault.app_user
                                   WHERE sub = current_setting('docvault.sub'))
            """;

    private static TestUsers users;

    @Inject OpenVaults vaults;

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

    /** The way of a person: the file comes in, and its document is in the list and alone. */
    @Test
    void aStoredFileIsADocument() throws Exception {
        UploadCall upload = new UploadCall(browser.browser());
        String id = upload.announced(UploadRows.content().length);
        JsonObject stored = answer(200, upload.put(id, UploadRows.content()));
        UUID document = UUID.fromString(stored.getJsonArray("documentIds").getString(0));

        JsonObject expected =
                new JsonObject()
                        .put("id", document.toString())
                        .put("uploadId", id)
                        .put("version", 1)
                        .put("name", "TEST-letter")
                        .put("mediaType", UploadCall.PDF)
                        .put("sizeBytes", UploadRows.content().length)
                        .put("readingState", "STORED")
                        .put("sharesUpload", false)
                        .put("createdAt", stored.getString("createdAt"));
        assertEquals(expected, answer(200, browser.document(document)));
        JsonObject page = answer(200, browser.query("{}"));
        JsonObject onePage =
                new JsonObject()
                        .put("items", new JsonArray().add(expected))
                        .put("total", 1)
                        .put("offset", 0)
                        .put("limit", 50);
        assertEquals(onePage, page);
    }

    @Test
    void eachFieldOfTheContentIsInTheView() throws Exception {
        UUID person = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        UUID id =
                users.asUser(
                        sub,
                        tx -> {
                            UUID upload = DocumentRows.addUpload(tx, "TEST-a", ReadingState.READ);
                            DocumentRows.addDocument(
                                    tx, upload, DocumentRows.wholeFile(upload, "TEST-b"));
                            return DocumentRows.addDocument(
                                    tx, upload, everyField(upload, person, other));
                        });

        JsonObject view = answer(200, browser.document(id));

        view.remove("id");
        view.remove("uploadId");
        view.remove("createdAt");
        JsonObject expected =
                new JsonObject(
                        """
                        {"version": 1, "firstPage": 1, "lastPage": 2, "name": "TEST-letter 1-2",
                         "type": {"value": "TEST-pack.type.a", "state": "CHECKED"},
                         "year": {"value": 1970, "state": "UNCLEAR",
                                  "place": {"page": 1, "box": [0.1, 0.2, 0.3, 0.4]},
                                  "differs": {"value": 1971}},
                         "person": {"value": "%s", "state": "MACHINE"},
                         "issuer": {"state": "CHECKED"},
                         "personText": "TEST-person",
                         "documentDate": {"value": "1970-01-01", "state": "MACHINE"},
                         "mediaType": "application/pdf", "sizeBytes": 9, "readingState": "READ",
                         "duplicate": {"kind": "SAME_FILE", "otherDocumentId": "%s"},
                         "sharesUpload": true}
                        """
                                .formatted(person, other));
        assertEquals(expected, view);
    }

    private static DocumentContentV1 everyField(UUID upload, UUID person, UUID other) {
        List<BigDecimal> box =
                List.of(
                        new BigDecimal("0.1"),
                        new BigDecimal("0.2"),
                        new BigDecimal("0.3"),
                        new BigDecimal("0.4"));
        return new DocumentContentV1(
                upload,
                Optional.of(1),
                Optional.of(2),
                "TEST-letter 1-2",
                true,
                Optional.of(plain(Optional.of("TEST-pack.type.a"), ValueState.CHECKED)),
                Optional.of(
                        new Attribute<>(
                                Optional.of(1970),
                                ValueState.UNCLEAR,
                                Optional.of(new Place(1, box)),
                                Optional.of(new Difference<>(1971, Optional.empty())))),
                Optional.of(plain(Optional.of(person), ValueState.MACHINE)),
                Optional.of(plain(Optional.empty(), ValueState.CHECKED)),
                Optional.of("TEST-person"),
                Optional.of(plain(Optional.of(LocalDate.EPOCH), ValueState.MACHINE)),
                Optional.of(
                        new Duplicate(
                                Duplicate.Kind.SAME_FILE,
                                other,
                                Optional.empty(),
                                Optional.empty())),
                Optional.of("TEST-pack"),
                Optional.of("TEST-version"));
    }

    private static <T> Attribute<T> plain(Optional<T> value, ValueState state) {
        return new Attribute<>(value, state, Optional.empty(), Optional.empty());
    }

    /** Those of one transaction have the same time, so only their IDs keep the pages apart. */
    @Test
    void whileNothingChangesTwoPagesNeverShareOrLoseADocument() throws Exception {
        List<UUID> old = add(5);
        UUID newest = users.asUser(sub, DocumentRows::add).document();
        old.sort((a, b) -> a.toString().compareTo(b.toString()));
        List<UUID> all = new ArrayList<>(List.of(newest));
        all.addAll(old);

        assertEquals(all, idsOf(browser.page(0, 200)));
        List<UUID> seen = new ArrayList<>();
        for (int offset = 0; offset < all.size(); offset += 2) {
            JsonObject page = browser.page(offset, 2);
            assertEquals(6, page.getInteger("total"));
            assertEquals(offset, page.getInteger("offset"));
            assertEquals(2, page.getInteger("limit"));
            assertEquals(2, page.getJsonArray("items").size());
            seen.addAll(idsOf(page));
        }
        assertEquals(all, seen);

        JsonObject behindTheEnd = browser.page(6, 2);
        assertEquals(List.of(), idsOf(behindTheEnd));
        assertEquals(6, behindTheEnd.getInteger("total"));
    }

    private List<UUID> add(int number) {
        return users.asUser(
                sub,
                tx -> {
                    List<UUID> ids = new ArrayList<>();
                    for (int i = 0; i < number; i++) {
                        ids.add(DocumentRows.add(tx).document());
                    }
                    return ids;
                });
    }

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {
                "{\"limit\": 201}|limit|too_large",
                "{\"limit\": 0}|limit|too_small",
                "{\"offset\": -1}|offset|too_small",
                "{\"offset\": 2147483648}|offset|too_large",
                "{\"filter\": {\"years\": [1970]}}|filter|not_allowed",
                "{\"filter\": {\"issuers\": [\"CANARY-issuer\"]}}|filter|not_allowed",
                "{\"filter\": {\"CANARY-name\": null}}|filter|not_allowed",
                "{\"withCounts\": true}|withCounts|not_allowed",
                "{\"sort\": {\"by\": \"NAME\", \"direction\": \"DESC\"}}|sort|not_allowed",
                "{\"sort\": {\"by\": \"UPLOADED\", \"direction\": \"ASC\"}}|sort|not_allowed",
                "{\"sort\": {\"by\": \"UPLOADED\"}}|sort|not_allowed"
            })
    void whatIsNotBuiltYetIsRefused(String body, String field, String code) throws Exception {
        JsonObject refused = assertRefused(400, "invalid_field", browser.query(body));

        assertEquals(
                "[{\"name\":\"%s\",\"code\":\"%s\"}]".formatted(field, code),
                refused.getJsonArray("fields").encode());
    }

    @Test
    void theDefaultsMayBeSent() throws Exception {
        UUID id = users.asUser(sub, DocumentRows::add).document();
        String sent =
                """
                {"filter": {}, "withCounts": false, "offset": 0, "limit": 200,
                 "sort": {"by": "UPLOADED", "direction": "DESC"}}
                """;

        assertEquals(List.of(id), idsOf(answer(200, browser.query(sent))));
        assertRefused(400, "malformed_request", browser.query("{\"CANARY-name\": 1}"));
        assertRefused(400, "malformed_request", browser.query("{\"limit\": \"50\"}"));
        assertRefused(400, "malformed_request", browser.query(""));
    }

    @Test
    void theLogHasOneLineForADocumentAndASession() throws Exception {
        Ids ids = users.asUser(sub, DocumentRows::add);
        answer(200, browser.query("{}"));
        answer(200, browser.upload(ids.upload()));
        assertRefused(404, "not_found", browser.document(UUID.randomUUID()));
        assertEquals("0 in 0", opened(ids.document()));

        Callable<Integer> read = () -> browser.document(ids.document()).statusCode();
        try (ExecutorService threads = Executors.newFixedThreadPool(4)) {
            for (Future<Integer> status : threads.invokeAll(Collections.nCopies(4, read))) {
                assertEquals(200, status.get());
            }
        }
        assertEquals("1 in 1", opened(ids.document()));

        TestUnlock.open(users, sub, browser.browser());
        answer(200, browser.document(ids.document()));
        answer(200, browser.document(ids.document()));
        assertEquals("2 in 2", opened(ids.document()));
    }

    private String opened(UUID document) {
        return users.asUser(
                sub,
                tx ->
                        tx.one(
                                        OPENED,
                                        statement -> statement.setObject(1, document),
                                        row -> row.getString(1))
                                .orElseThrow());
    }

    /** The answer is the same for a document that is there and for one that is not. */
    @Test
    void aLockedVaultSaysNothing() throws Exception {
        Ids ids = users.asUser(sub, DocumentRows::add);
        TestUnlock.lock(browser.browser());

        for (UUID id : List.of(ids.document(), UUID.randomUUID())) {
            JsonObject refused = assertRefused(423, "vault_locked", browser.document(id));
            assertNull(refused.getValue("fields"));
        }
        assertRefused(423, "vault_locked", browser.upload(ids.upload()));
        assertRefused(423, "vault_locked", browser.uploads(""));
        assertRefused(423, "vault_locked", browser.query("{}"));
        assertEquals("0 in 0", opened(ids.document()));
    }
}
