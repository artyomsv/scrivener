package docvault.service.vault;

import static docvault.service.vault.VaultCall.assertRefused;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import docvault.arch.Covers;
import docvault.service.db.PoolSettings;
import docvault.service.document.DocumentRows;
import docvault.service.document.DocumentRows.Ids;
import docvault.service.document.ReadCall;
import docvault.service.log.LogLines;
import docvault.service.ops.TestCertificate;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.vault.UnlockUsers.User;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonObject;
import jakarta.inject.Inject;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Documents and uploads while a key change runs. One whose old key is gone is not damaged: the
 * operator can perhaps still save it.
 */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers("FR-35")
class OldKeyDocumentTest {

    private static final String BROKEN_KEY =
            """
            UPDATE vault.data_key
               SET locked_key = set_byte(locked_key, 20, get_byte(locked_key, 20) # 1)
             WHERE record_type = '%s' AND record_id = '%s'
            """;

    private static KeyChangeUsers users;

    @Inject OpenVaults vaults;

    private User user;
    private ReadCall browser;
    private Ids whole;
    private Ids lost;

    @BeforeAll
    static void connectToTheDatabase() {
        users = new KeyChangeUsers();
    }

    @AfterAll
    static void deleteTheUsers() {
        users.close();
    }

    @BeforeEach
    void changeTheKeyOfAVaultWithTwoDocuments() throws Exception {
        user = users.open();
        browser = new ReadCall(user.browser.browser());
        whole = users.users.connection.asUser(user.sub, DocumentRows::add);
        lost = users.users.connection.asUser(user.sub, DocumentRows::add);
        users.replaceTheCode(user);
    }

    @AfterEach
    void closeTheVaults() {
        TestPlaces.free(vaults);
    }

    @Test
    void aDocumentWithoutItsOldKeyIsNotDamaged() throws Exception {
        user.change(BROKEN_KEY.formatted("document", lost.document()));

        List<JsonObject> seen = new ArrayList<>();
        List<JsonObject> log = logOf(() -> seen.addAll(items(browser.query("{}"))));

        assertMissing(seen.getFirst(), lost.document().toString());
        assertFalse(seen.getFirst().containsKey("name"));
        assertWhole(seen.get(1), whole.document().toString());
        assertEquals(List.of("old_key_missing document 1"), log.stream().map(this::text).toList());
        assertRefused(409, "old_key_missing", browser.document(lost.document()));
        assertEquals(200, browser.document(whole.document()).statusCode());
    }

    /**
     * The operator can perhaps still save the old content, so a new name does not write over it.
     */
    @Test
    void onlyADocumentWithItsKeyGetsANewName() throws Exception {
        user.change(BROKEN_KEY.formatted("document", lost.document()));
        String wanted = "{\"version\": 1, \"name\": \"TEST-new\"}";
        List<String> before = stored();

        assertRefused(409, "old_key_missing", browser.change(lost.document(), wanted));

        assertEquals(before, stored());
        assertEquals(200, browser.change(whole.document(), wanted).statusCode());
    }

    private List<String> stored() {
        return users.users.connection.asUser(user.sub, DocumentRows::stored);
    }

    /** The document itself opens, so it keeps its name. */
    @Test
    void anUploadWithoutItsOldKeyIsNotDamaged() throws Exception {
        user.change(BROKEN_KEY.formatted("upload", lost.upload()));

        List<JsonObject> uploads = items(browser.uploads(""));
        List<JsonObject> documents = items(browser.query("{}"));

        assertMissing(uploads.getFirst(), lost.upload().toString());
        assertWhole(uploads.get(1), whole.upload().toString());
        assertMissing(documents.getFirst(), lost.document().toString());
        assertEquals("TEST-letter", documents.getFirst().getString("name"));
        assertWhole(documents.get(1), whole.document().toString());
        assertRefused(409, "old_key_missing", browser.upload(lost.upload()));
        assertRefused(409, "old_key_missing", browser.document(lost.document()));
    }

    private static void assertMissing(JsonObject view, String id) {
        assertEquals(id, view.getString("id"));
        assertEquals(true, view.getBoolean("oldKeyMissing"));
        assertFalse(view.containsKey("contentDamaged"));
    }

    private static void assertWhole(JsonObject view, String id) {
        assertEquals(id, view.getString("id"));
        assertFalse(view.containsKey("oldKeyMissing"));
        assertFalse(view.containsKey("contentDamaged"));
    }

    private static List<JsonObject> items(HttpResponse<String> page) {
        assertEquals(200, page.statusCode(), page::body);
        return new JsonObject(page.body())
                .getJsonArray("items").stream().map(JsonObject.class::cast).toList();
    }

    private interface Work {
        void run() throws Exception;
    }

    /** The lines about a record that does not open. */
    private static List<JsonObject> logOf(Work work) {
        return LogLines.ofRequests(
                        () -> {
                            try {
                                work.run();
                            } catch (Exception e) {
                                throw new IllegalStateException(e);
                            }
                        })
                .stream()
                .filter(line -> line.containsKey("recordType"))
                .toList();
    }

    private String text(JsonObject line) {
        return line.getString("event")
                + " "
                + line.getString("recordType")
                + " "
                + line.getValue("count");
    }
}
