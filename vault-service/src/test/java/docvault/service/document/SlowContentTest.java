package docvault.service.document;

import static docvault.service.document.UploadCall.answer;
import static docvault.service.document.UploadCall.assertRefused;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.account.TestUsers;
import docvault.service.db.PoolSettings;
import docvault.service.deletion.DeletionTarget;
import docvault.service.deletion.Deletions;
import docvault.service.ops.TestCertificate;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.storage.TestStorage;
import docvault.service.vault.TestUnlock;
import docvault.service.vault.dao.TestVaults;
import docvault.service.web.TestClock;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.io.IOException;
import java.time.Duration;
import java.util.Arrays;
import java.util.Locale;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** A content that comes in parts, and what happens in the meantime (docs/spec/05, section 3.4). */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-20", "NFR-24"})
class SlowContentTest {

    /** The service waits for more, because it looks at the first 1,024 bytes together. */
    private static final int PART = 500;

    private static final int SIZE = 2_000;

    private static TestUsers users;

    @Inject OpenVaults vaults;
    @Inject TestStorage storage;
    @Inject TestClock clock;
    @Inject Deletions deletions;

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
        SlowUpload.waitUntilStarted(0);
        sub = users.add();
        browser = new UploadCall(TestUnlock.openNew(users, sub));
    }

    @AfterEach
    void closeTheVaults() {
        storage.memory.afterPut = name -> {};
        TestPlaces.free(vaults);
    }

    /** The wrong type deletes an upload, but not one that has its content already. */
    @Test
    void aWrongContentDoesNotDeleteTheOneThatWasStoredMeanwhile() throws Exception {
        String id = browser.announced(SIZE);
        storage.memory.files.clear();

        try (SlowUpload wrong = new SlowUpload(browser, id, SIZE, new byte[PART])) {
            SlowUpload.waitUntilStarted(1);
            answer(200, browser.put(id, pdf(SIZE)));
            wrong.send(new byte[SIZE - PART]);
            assertRefusal("422", "file_type_refused", wrong);
        }

        assertEquals("v2, 1, CANCELLED, STORED", state(id));
        assertEquals(1, storage.memory.files.size());
    }

    /**
     * After the first content, the user can plan the deletion of the upload. A second content must
     * not take this plan for the one of its own upload.
     */
    @Test
    void aSecondEndDoesNotCancelANewPlan() throws Exception {
        String id = browser.announced(SIZE);
        storage.memory.afterPut =
                name -> {
                    storage.memory.afterPut = next -> {};
                    storeAndPlan(id);
                };

        assertRefused(409, "state_conflict", browser.put(id, pdf(SIZE)));

        assertEquals("v2, 1, CANCELLED+PLANNED, DELETE_PENDING+STORED", state(id));
    }

    /** It takes longer than the wait after a refused body, which must not end a good one. */
    @Test
    void aSlowContentIsStoredAndKeepsItsAnswer() throws Exception {
        String id = browser.announced(SIZE);
        byte[] content = pdf(SIZE);

        try (SlowUpload slow = new SlowUpload(browser, id, SIZE, Arrays.copyOf(content, PART))) {
            SlowUpload.waitUntilStarted(1);
            Thread.sleep(Duration.ofSeconds(3));
            slow.send(Arrays.copyOfRange(content, PART, SIZE));

            String text = slow.firstAnswer();
            assertTrue(text.startsWith("HTTP/1.1 200 "), text);
            assertTrue(text.contains("\"readingState\":\"STORED\""), text);
            assertFalse(text.toLowerCase(Locale.ROOT).contains("connection: close"), text);
        }

        assertEquals("v2, 1, CANCELLED, STORED", state(id));
    }

    /** All bytes come, but the last ones too late. */
    @Test
    void aBodyThatNeedsMoreThan15MinutesIsGivenUp() throws Exception {
        String id = browser.announced(SIZE);
        byte[] content = pdf(SIZE);

        try (SlowUpload slow = new SlowUpload(browser, id, SIZE, Arrays.copyOf(content, PART))) {
            SlowUpload.waitUntilStarted(1);
            clock.skip(Duration.ofMinutes(15));
            slow.send(Arrays.copyOfRange(content, PART, SIZE));
            assertRefusal("422", "size_mismatch", slow);
        }

        assertTrue(state(id).startsWith("v1, 0, PLANNED"), state(id));
    }

    private static void assertRefusal(String status, String code, SlowUpload upload)
            throws IOException {
        String text = upload.firstAnswer();
        assertTrue(text.startsWith("HTTP/1.1 " + status + " "), text);
        assertTrue(text.contains("\"code\":\"" + code + "\""), text);
    }

    private void storeAndPlan(String id) {
        try {
            answer(200, browser.put(id, pdf(SIZE)));
        } catch (IOException | InterruptedException e) {
            throw new IllegalStateException(e);
        }
        users.asUser(
                sub,
                tx -> {
                    deletions.plan(
                            tx,
                            TestVaults.mine(tx),
                            DeletionTarget.UPLOAD,
                            UUID.fromString(id),
                            Duration.ofHours(1));
                    return true;
                });
    }

    private static byte[] pdf(int size) {
        return Arrays.copyOf(UploadRows.content(), size);
    }

    private String state(String id) {
        return UploadRows.state(users, sub, id);
    }
}
