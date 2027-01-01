package docvault.service.document;

import static docvault.service.document.UploadCall.answer;
import static docvault.service.document.UploadCall.assertRefused;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import docvault.arch.Covers;
import docvault.service.account.TestUsers;
import docvault.service.db.Binder;
import docvault.service.db.PoolSettings;
import docvault.service.db.TestDatabase.Role;
import docvault.service.db.TestSql;
import docvault.service.document.DocumentRows.Ids;
import docvault.service.log.LogLines;
import docvault.service.ops.TestCertificate;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.vault.TestUnlock;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import jakarta.inject.Inject;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** A document or an upload that does not open any more hides no other one in a list. */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-35", "NFR-05"})
class DamagedDocumentTest {

    /** The table comes first, and then the ID. */
    private static final String BROKEN_CONTENT =
            """
            UPDATE vault.%1$s
               SET locked_content = set_byte(locked_content, 20, get_byte(locked_content, 20) # 1)
             WHERE id = '%2$s'
            """;

    private static final String BROKEN_KEY =
            """
            UPDATE vault.data_key
               SET locked_key = set_byte(locked_key, 20, get_byte(locked_key, 20) # 1)
             WHERE record_type = '%1$s' AND record_id = '%2$s'
            """;

    private static final String LOST_KEY =
            "DELETE FROM vault.data_key WHERE record_type = '%1$s' AND record_id = '%2$s'";

    private static final String NEWER_CONTENT =
            """
            UPDATE vault.%1$s SET locked_content = set_byte(locked_content, 0, 2)
             WHERE id = '%2$s'
            """;

    private static final String DAMAGED = "record_content_damaged";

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

    @ParameterizedTest
    @ValueSource(strings = {BROKEN_CONTENT, BROKEN_KEY, LOST_KEY})
    void aDamagedDocumentHidesNoOtherOne(String damage) throws Exception {
        Ids whole = users.asUser(sub, DocumentRows::add);
        Ids damaged = users.asUser(sub, DocumentRows::add);
        JsonObject before = answer(200, browser.document(whole.document()));
        change(damage, "document", damaged.document());

        List<JsonObject> seen = new ArrayList<>();
        List<JsonObject> log = logOf(() -> seen.addAll(items(browser.query("{}"))));

        // The page needs this to ask before a deletion: the file of this document goes with it.
        assertEquals(
                marked(seen.getFirst(), damaged.document()).put("sharesUpload", false),
                seen.getFirst());
        assertEquals(before, seen.get(1));
        assertEquals(2, seen.size());
        assertEquals(List.of(DAMAGED + " document 1"), alarms(log));
        assertNoId(log, damaged);
        assertRefused(500, "internal_error", browser.document(damaged.document()));
        assertEquals(before, answer(200, browser.document(whole.document())));
        // The upload is whole, and it still names its document.
        assertEquals(
                List.of(damaged.document().toString()),
                answer(200, browser.upload(damaged.upload()))
                        .getJsonArray("documentIds")
                        .getList());
    }

    /** A new name would write over a content that the operator can perhaps still save. */
    @ParameterizedTest
    @ValueSource(strings = {BROKEN_CONTENT, BROKEN_KEY, LOST_KEY, NEWER_CONTENT})
    void aDocumentThatDoesNotOpenGetsNoNewName(String damage) throws Exception {
        Ids damaged = users.asUser(sub, DocumentRows::add);
        change(damage, "document", damaged.document());

        assertNoNewName(damaged);
    }

    /** The answer needs the upload, so nothing is written without it. */
    @Test
    void aDocumentOfADamagedUploadGetsNoNewName() throws Exception {
        Ids damaged = users.asUser(sub, DocumentRows::add);
        change(BROKEN_CONTENT, "upload", damaged.upload());

        assertNoNewName(damaged);
    }

    private void assertNoNewName(Ids damaged) throws Exception {
        List<String> before = users.asUser(sub, DocumentRows::stored);
        String wanted = "{\"version\": 1, \"name\": \"TEST-new\"}";

        assertRefused(500, "internal_error", browser.change(damaged.document(), wanted));

        assertEquals(before, users.asUser(sub, DocumentRows::stored));
    }

    /** The document keeps its name. Only what the upload says is missing. */
    @ParameterizedTest
    @ValueSource(strings = {BROKEN_CONTENT, BROKEN_KEY, LOST_KEY})
    void aDamagedUploadHidesNoOtherOne(String damage) throws Exception {
        Ids whole = users.asUser(sub, DocumentRows::add);
        Ids damaged = users.asUser(sub, DocumentRows::add);
        JsonObject upload = answer(200, browser.upload(whole.upload()));
        JsonObject document = answer(200, browser.document(whole.document()));
        JsonObject named = answer(200, browser.document(damaged.document()));
        change(damage, "upload", damaged.upload());

        List<JsonObject> uploads = new ArrayList<>();
        List<JsonObject> documents = new ArrayList<>();
        List<JsonObject> log =
                logOf(() -> {
                    uploads.addAll(items(browser.uploads("")));
                    return documents.addAll(items(browser.query("{}")));
                });

        assertEquals(
                marked(uploads.getFirst(), damaged.upload())
                        .put("documentIds", new JsonArray().add(damaged.document().toString())),
                uploads.getFirst());
        assertEquals(List.of(upload), uploads.subList(1, uploads.size()));
        named.remove("mediaType");
        named.remove("sizeBytes");
        named.remove("readingState");
        assertEquals(List.of(named.put("contentDamaged", true), document), documents);
        assertEquals(List.of(DAMAGED + " upload 1", DAMAGED + " upload 1"), alarms(log));
        assertNoId(log, damaged);
        assertRefused(500, "internal_error", browser.upload(damaged.upload()));
        assertRefused(500, "internal_error", browser.document(damaged.document()));
    }

    /** Somebody with the database put the document below another file. */
    @Test
    void aMovedDocumentIsMarkedAndNamesNoUpload() throws Exception {
        Ids whole = users.asUser(sub, DocumentRows::add);
        Ids moved = users.asUser(sub, DocumentRows::add);
        TestSql.run(
                Role.MIGRATE,
                """
                BEGIN;
                ALTER TABLE vault.document NO FORCE ROW LEVEL SECURITY;
                UPDATE vault.document SET upload_id = '%s' WHERE id = '%s';
                ALTER TABLE vault.document FORCE ROW LEVEL SECURITY;
                COMMIT
                """
                        .formatted(whole.upload(), moved.document()));

        List<JsonObject> seen = new ArrayList<>();
        List<JsonObject> log = logOf(() -> seen.addAll(items(browser.query("{}"))));

        assertEquals(2, seen.size());
        for (JsonObject view : seen) {
            boolean isMoved = view.getString("id").equals(moved.document().toString());
            assertEquals(isMoved ? null : "TEST-letter", view.getString("name"));
            assertEquals(isMoved ? null : whole.upload().toString(), view.getString("uploadId"));
            assertEquals(isMoved ? true : null, view.getBoolean("contentDamaged"));
        }
        assertEquals(List.of("record_moved document null", DAMAGED + " document 1"), alarms(log));
        assertNoId(log, moved);
        assertRefused(500, "internal_error", browser.document(moved.document()));
    }

    /** After a step back to an older build. Nothing is damaged, so nothing is shown like that. */
    @Test
    void aNewerFormatIsNoDamage() throws Exception {
        Ids ids = users.asUser(sub, DocumentRows::add);
        change(NEWER_CONTENT, "document", ids.document());

        assertRefused(500, "internal_error", browser.query("{}"));
        assertRefused(500, "internal_error", browser.document(ids.document()));

        change(NEWER_CONTENT, "upload", ids.upload());
        assertRefused(500, "internal_error", browser.uploads(""));
    }

    /** What stays of a damaged record. The time comes from the answer. */
    private static JsonObject marked(JsonObject seen, UUID id) {
        return new JsonObject()
                .put("id", id.toString())
                .put("version", 1)
                .put("createdAt", seen.getString("createdAt"))
                .put("contentDamaged", true);
    }

    private static List<JsonObject> items(HttpResponse<String> page) {
        return answer(200, page).getJsonArray("items").stream()
                .map(JsonObject.class::cast)
                .toList();
    }

    private static List<String> alarms(List<JsonObject> log) {
        return log.stream()
                .filter(line -> line.containsKey("recordType"))
                .map(line ->
                        line.getString("event")
                                + " "
                                + line.getString("recordType")
                                + " "
                                + line.getValue("count"))
                .toList();
    }

    private static void assertNoId(List<JsonObject> log, Ids ids) {
        assertFalse(log.toString().contains(ids.document().toString()), log::toString);
        assertFalse(log.toString().contains(ids.upload().toString()), log::toString);
    }

    private void change(String sql, String table, UUID id) {
        String statement = sql.formatted(table, id);
        int changed = users.asUser(sub, tx -> tx.update(statement, Binder.NONE));
        assertEquals(1, changed);
    }

    private static List<JsonObject> logOf(Callable<Boolean> work) {
        return LogLines.ofRequests(() -> {
            try {
                work.call();
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
    }
}
