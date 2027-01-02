package docvault.service.document;

import static docvault.service.document.UploadCall.PDF;
import static docvault.service.document.UploadCall.answer;
import static docvault.service.document.UploadCall.assertRefused;
import static docvault.service.document.UploadCall.file;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.account.TestUsers;
import docvault.service.db.AllRows;
import docvault.service.db.PoolSettings;
import docvault.service.db.StoredText;
import docvault.service.document.UploadContentV1.MediaType;
import docvault.service.document.UploadContentV1.ReadingState;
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
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * The name of a file and the mark of a login are in no log line, no error answer and no table in a
 * readable form.
 */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-20", "NFR-24"})
class UploadSecretsTest {

    private static final String NAME = "CANARY-upload-name.pdf";

    private static final String OTHER_MARK = "CANARY-login-mark-000";

    /** The rows of both tests are in the database at the same time. */
    private static final String PLANTED_NAME = "CANARY-planted-name.pdf";

    private static TestUsers users;

    @Inject OpenVaults vaults;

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
        TestPlaces.free(vaults);
    }

    /** A good request, and one for each kind of refusal. */
    @Test
    void theNameIsInNoLogNoErrorAndNoTable() throws Exception {
        String own = browser.browser().me().getString("loginMark");
        UUID key = UUID.randomUUID();
        String good = file("CANARY-folder/" + NAME, 1, PDF).encode();
        String broken = "{\"name\": \"" + NAME + "\", \"" + NAME + "\": 1}";

        String log =
                logOf(() -> {
                    assertEquals(NAME, answer(201, browser.announce(good, key)).getString("name"));
                    assertEquals(NAME, answer(201, browser.announce(good, key)).getString("name"));
                    JsonObject other = file(NAME, 2, PDF);
                    assertRefused(
                            409, "idempotency_conflict", browser.announce(other.encode(), key));
                    assertRefused(422, "file_type_refused", browser.announce(file(NAME, 1, NAME)));
                    assertRefused(
                            413, "file_too_large", browser.announce(file(NAME, 50_000_001, PDF)));
                    assertRefused(400, "invalid_field", browser.announce(file(NAME, 0, PDF)));
                    assertRefused(
                            400, "malformed_request", browser.announce(broken, UUID.randomUUID()));
                    HttpResponse<String> foreign =
                            browser.announceFor(List.of(OTHER_MARK), good, UUID.randomUUID());
                    assertRefused(409, "other_login", foreign);
                    assertFalse(foreign.body().contains(own), foreign::body);
                    assertFalse(foreign.body().contains(OTHER_MARK), foreign::body);
                    return true;
                });

        assertTrue(log.contains(UploadCall.PATH), log);
        for (String secret : List.of("CANARY-", sub, own)) {
            assertFalse(log.contains(secret), log);
        }
        String tables = AllRows.text();
        for (String secret : List.of(NAME, "CANARY-folder", OTHER_MARK, own)) {
            assertFalse(StoredText.isIn(tables, secret), secret);
        }
    }

    /** The planted fault: an upload that nobody locked. The test above would see it. */
    @Test
    void aReadableNameIsFound() throws Exception {
        answer(201, browser.announce());
        UploadContentV1 content =
                new UploadContentV1(
                        PLANTED_NAME,
                        MediaType.PDF,
                        1,
                        Optional.empty(),
                        Optional.empty(),
                        ReadingState.RECEIVING,
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        List.of());
        byte[] frame = new UploadFormat().write(content);
        // The database wants the number of the format in the first byte.
        byte[] readable = ByteBuffer.allocate(frame.length + 1).put((byte) 1).put(frame).array();
        users.asUser(
                sub,
                tx ->
                        tx.update(
                                "UPDATE vault.upload SET locked_content = ?",
                                statement -> statement.setBytes(1, readable)));

        assertTrue(StoredText.isIn(AllRows.text(), PLANTED_NAME));
    }

    private static String logOf(Callable<Boolean> work) {
        return LogLines.ofRequests(
                        () -> {
                            try {
                                work.call();
                            } catch (Exception e) {
                                throw new IllegalStateException(e);
                            }
                        })
                .toString();
    }
}
