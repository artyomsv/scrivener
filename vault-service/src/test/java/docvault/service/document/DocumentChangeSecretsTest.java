package docvault.service.document;

import static docvault.service.document.UploadCall.answer;
import static docvault.service.document.UploadCall.assertRefused;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.account.TestUsers;
import docvault.service.db.AllRows;
import docvault.service.db.PoolSettings;
import docvault.service.db.StoredText;
import docvault.service.document.DocumentRows.Ids;
import docvault.service.log.LogLines;
import docvault.service.ops.TestCertificate;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.vault.TestUnlock;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonObject;
import jakarta.inject.Inject;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** The new name of a document is in no log line, no error answer and no table. */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-35", "NFR-01"})
class DocumentChangeSecretsTest {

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

    /** A good request and one for each kind of refusal. */
    @Test
    void theNameIsInNoLogNoErrorAndNoTable() throws Exception {
        String name = "CANARY-new-name";
        Ids ids = users.asUser(sub, DocumentRows::add);

        String log = LogLines.ofRequests(() -> changeInEachWay(ids, name)).toString();

        assertTrue(log.contains("/api/documents/{documentId}"), log);
        for (String secret : List.of("CANARY-", sub, ids.document().toString())) {
            assertFalse(log.contains(secret), log);
        }
        assertFalse(StoredText.isIn(AllRows.text(), name));
    }

    private void changeInEachWay(Ids ids, String name) {
        try {
            assertEquals(name, answer(200, change(ids, 1, name)).getString("name"));
            assertRefused(409, "version_conflict", change(ids, 1, name));
            assertRefused(400, "invalid_field", change(ids, 2, name + "\n" + name));
            String broken = "{\"" + name + "\": 1}";
            assertRefused(400, "malformed_request", browser.change(ids.document(), broken));
            Ids unknown = new Ids(ids.upload(), UUID.randomUUID());
            assertRefused(404, "not_found", change(unknown, 1, name));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** The planted fault: a document that nobody locked. The test above would see it. */
    @Test
    void aReadableNameIsFound() throws Exception {
        String name = "CANARY-planted-document";
        Ids ids = users.asUser(sub, DocumentRows::add);
        byte[] frame = new DocumentFormat().write(DocumentRows.wholeFile(ids.upload(), name));
        // The database wants the number of the format in the first byte.
        byte[] readable = ByteBuffer.allocate(frame.length + 1).put((byte) 1).put(frame).array();
        users.asUser(
                sub,
                tx ->
                        tx.update(
                                "UPDATE vault.document SET locked_content = ?",
                                statement -> statement.setBytes(1, readable)));

        assertTrue(StoredText.isIn(AllRows.text(), name));
    }

    private HttpResponse<String> change(Ids ids, int version, String name) throws Exception {
        return browser.change(ids.document(), body(version, name));
    }

    private static String body(int version, String name) {
        return new JsonObject().put("version", version).put("name", name).encode();
    }
}
