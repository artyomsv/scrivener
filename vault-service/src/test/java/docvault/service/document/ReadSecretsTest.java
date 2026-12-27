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
import docvault.service.log.LogLines;
import docvault.service.ops.TestCertificate;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.vault.LockedRecord;
import docvault.service.vault.OpenedRecord;
import docvault.service.vault.TestUnlock;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** What a person reads is in no log line, no error answer and no text of a view. */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-35", "NFR-24"})
class ReadSecretsTest {

    private static final String NAME = "CANARY-read-name";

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

    @Test
    void theNameIsOnlyInTheGoodAnswer() {
        Ids ids = users.asUser(sub, tx -> DocumentRows.add(tx, NAME, ReadingState.STORED));

        String log = LogLines.ofRequests(() -> readAll(ids)).toString();

        for (String route :
                List.of(
                        "/api/uploads/{uploadId}",
                        "/api/documents/{documentId}",
                        "/api/documents/query")) {
            assertTrue(log.contains(route), log);
        }
        for (String secret :
                List.of("CANARY-", sub, ids.document().toString(), ids.upload().toString())) {
            assertFalse(log.contains(secret), log);
        }
    }

    private void readAll(Ids ids) {
        try {
            String file = NAME + ".pdf";
            assertEquals(NAME, answer(200, browser.document(ids.document())).getString("name"));
            assertEquals(file, answer(200, browser.upload(ids.upload())).getString("name"));
            assertTrue(browser.query("{}").body().contains(NAME));
            assertTrue(browser.uploads("").body().contains(file));
            assertRefused(
                    400,
                    "invalid_field",
                    browser.query("{\"filter\": {\"issuers\": [\"" + NAME + "\"]}}"));
            assertRefused(400, "malformed_request", browser.query("{\"" + NAME + "\": 1}"));
            assertRefused(400, "malformed_request", browser.uploads("?" + NAME + "=1"));
            assertRefused(400, "invalid_field", browser.uploads("?limit=" + NAME));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void theTextOfAViewHasNoName() {
        UUID id = UUID.randomUUID();
        DocumentView view =
                DocumentView.of(
                        new LockedDocument(new UploadId(id), Instant.EPOCH, false, record(id)),
                        DocumentRows.wholeFile(id, NAME),
                        OpenedRecord.damaged());

        assertEquals(NAME, view.name());
        assertEquals("DocumentView[" + id + ", v1]", view.toString());
    }

    private static LockedRecord record(UUID id) {
        return new LockedRecord(id, 1, new byte[0], new byte[0], 1);
    }
}
