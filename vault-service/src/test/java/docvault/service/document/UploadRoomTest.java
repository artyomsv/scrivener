package docvault.service.document;

import static docvault.service.document.UploadCall.answer;
import static docvault.service.document.UploadCall.assertRefused;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.account.TestUsers;
import docvault.service.db.Binder;
import docvault.service.db.PoolSettings;
import docvault.service.db.Sql;
import docvault.service.deletion.DeletionRound;
import docvault.service.document.UploadLimitsTest.Limit;
import docvault.service.ops.TestCertificate;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.storage.StoreFault;
import docvault.service.storage.TestStorage;
import docvault.service.vault.TestUnlock;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.net.http.HttpResponse;
import java.util.Optional;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** L15 before the first byte: files of failed tries take the space of the vault too. */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-20", "NFR-24"})
class UploadRoomTest {

    private static final long ALL = 5_000_000_000L;

    /** The file of {@link UploadRows#content()} with its padding. */
    private static final long SMALL = 256;

    /** 30 minutes for the late end of S3, and 2 minutes for the purge. */
    private static final int AFTER_A_FAILURE = 32 * 60;

    /** L18, and 2 minutes for the purge. */
    private static final int AFTER_A_START = 62 * 60;

    private static final String FILES = "SELECT count(*)::text FROM vault.stored_object";

    /** The file was complete once: the user deleted it, or it is old after "lost or stolen". */
    private static final String DELETE_COMPLETE_FILES =
            """
            UPDATE vault.stored_object
               SET state = 'DELETE_PENDING', delete_after = now() + interval '35 days'
             WHERE state = 'STORED'
            """;

    private static TestUsers users;

    @Inject Sql sql;
    @Inject OpenVaults vaults;
    @Inject TestStorage storage;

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
        storage.memory.faultOfWrite = Optional.empty();
        TestPlaces.free(vaults);
    }

    /** The same upload works again after the time that the answer named. */
    @Test
    void failedFilesNeverTakeMoreThanTheRoomOfTheVault() throws Exception {
        Runnable purge = DeletionRound.ofFailedWrites(sql, storage);
        addFile("STORED", ALL - 2 * SMALL);
        String id = browser.announced(9);
        failOnce(id);
        failOnce(id);
        assertEquals("3", files());

        HttpResponse<String> refused = browser.put(id, UploadRows.content());

        assertRefused(429, "too_many_requests", refused);
        assertWait(AFTER_A_FAILURE, refused);
        assertEquals("3", files());

        afterMinutes(29, purge);
        assertRefused(429, "too_many_requests", browser.put(id, UploadRows.content()));
        afterMinutes(2, purge);
        assertEquals("1", files());
        answer(200, browser.put(id, UploadRows.content()));
    }

    /** The body never comes, so only a check before it can answer. */
    @Test
    void theRefusalNeedsNoByteOfTheBody() throws Exception {
        String waits = browser.announced(9);
        String full = browser.announced(9);

        addFile("WRITING", ALL);
        assertAnswerWithoutABody(waits, "429", "too_many_requests");

        addFile("STORED", ALL);
        assertAnswerWithoutABody(full, "422", "vault_full");
        assertEquals("v1, 0, PLANNED", UploadRows.state(users, sub, waits));
        assertEquals("v1, 0, PLANNED", UploadRows.state(users, sub, full));
    }

    /** Only bad luck, and enough room: nobody waits. */
    @Test
    void withRoomForBothAFailedFileStopsNobody() throws Exception {
        addFile("STORED", ALL - 2 * SMALL);
        String id = browser.announced(9);
        failOnce(id);

        answer(200, browser.put(id, UploadRows.content()));
    }

    /** To delete something must help at once, and not only when the file is gone from S3. */
    @Test
    void aFileThatWasCompleteOnceDoesNotCount() throws Exception {
        users.asUser(sub, Limit.L15::fill);
        String id = browser.announced(9);
        users.asUser(sub, Limit.L15::takeTheLastPlace);
        assertRefused(422, "vault_full", browser.put(id, UploadRows.content()));

        change(DELETE_COMPLETE_FILES);

        answer(200, browser.put(id, UploadRows.content()));
    }

    /** The first file that goes is not always enough. */
    @Test
    void theWaitEndsWhenEnoughIsFree() throws Exception {
        String id = browser.announced(9);
        failOnce(id);

        addFile("WRITING", ALL - SMALL);
        assertWait(AFTER_A_FAILURE, browser.put(id, UploadRows.content()));

        addFile("WRITING", SMALL);
        assertWait(AFTER_A_START, browser.put(id, UploadRows.content()));
    }

    private void afterMinutes(int minutes, Runnable purge) {
        users.asUser(sub, tx -> DeletionRound.letPass(tx, minutes));
        purge.run();
    }

    private void failOnce(String id) throws Exception {
        storage.memory.faultOfWrite = Optional.of(StoreFault.UNREACHABLE);
        assertRefused(503, "service_unavailable", browser.put(id, UploadRows.content()));
        storage.memory.faultOfWrite = Optional.empty();
    }

    private void assertAnswerWithoutABody(String id, String status, String code) throws Exception {
        try (SlowUpload upload = new SlowUpload(browser, id, 9, new byte[0])) {
            String answer = upload.firstAnswer();
            assertTrue(answer.startsWith("HTTP/1.1 " + status), answer);
            assertTrue(answer.contains("\"code\":\"" + code + "\""), answer);
        }
    }

    /** The clock of the database runs during the test, so the value can be a little smaller. */
    private static void assertWait(int seconds, HttpResponse<String> refused) {
        int wait = Integer.parseInt(refused.headers().firstValue("Retry-After").orElseThrow());
        assertTrue(wait <= seconds && wait > seconds - 60, () -> wait + " seconds");
    }

    private void addFile(String state, long paddedBytes) {
        users.asUser(sub, tx -> FilledVault.addFile(tx, "UPLOAD_FILE", state, paddedBytes));
    }

    private void change(String sql) {
        users.asUser(sub, tx -> tx.update(sql, Binder.NONE));
    }

    private String files() {
        return FilledVault.rows(users, sub, FILES).getFirst();
    }
}
