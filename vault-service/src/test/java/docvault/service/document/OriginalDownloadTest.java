package docvault.service.document;

import static docvault.service.document.UploadCall.answer;
import static docvault.service.document.UploadCall.assertRefused;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.account.TestBrowser;
import docvault.service.account.TestUsers;
import docvault.service.db.PoolSettings;
import docvault.service.document.DocumentRows.Ids;
import docvault.service.document.UploadContentV1.ReadingState;
import docvault.service.log.LogLines;
import docvault.service.ops.TestCertificate;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.storage.ObjectName;
import docvault.service.storage.StoreFault;
import docvault.service.storage.TestFiles;
import docvault.service.storage.TestStorage;
import docvault.service.vault.TestUnlock;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonObject;
import jakarta.inject.Inject;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.UnaryOperator;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** GET /api/documents/{documentId}/content gives the unchanged original, or says that it cannot. */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-10", "FR-21", "FR-32", "NFR-24"})
class OriginalDownloadTest {

    /** Three locked parts, so a fault can come after the first bytes of the answer. */
    private static final int SIZE = 2_500_000;

    private static final String NAME = "CANARY-original-name";

    private static final String ALARMS =
            """
            SELECT count(*)::text FROM audit.access_log
             WHERE action = 'SECURITY_ALARM' AND record_id = ?
               AND log_user_id = (SELECT log_user_id FROM vault.app_user
                                   WHERE sub = current_setting('docvault.sub'))
            """;

    private static TestUsers users;

    @Inject OpenVaults vaults;
    @Inject TestStorage storage;

    private String sub;
    private TestBrowser browser;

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
        browser = TestUnlock.openNew(users, sub);
    }

    @AfterEach
    void closeTheVaults() {
        storage.memory.reading = UnaryOperator.identity();
        storage.memory.fault = Optional.empty();
        TestPlaces.free(vaults);
    }

    @Test
    void theFileIsTheOriginalAndNoHeaderHoldsItsName() throws Exception {
        byte[] original = original(SIZE);
        Ids ids = stored(original);

        HttpResponse<byte[]> file = browser.download(pathOf(ids.document()));

        assertEquals(200, file.statusCode());
        assertArrayEquals(original, file.body());
        assertEquals("attachment", header(file, "Content-Disposition"));
        assertEquals("application/octet-stream", header(file, "Content-Type"));
        assertEquals("no-store", header(file, "Cache-Control"));
        assertEquals("nosniff", header(file, "X-Content-Type-Options"));
        assertEquals("none", header(file, "Accept-Ranges"));
        assertEquals(Integer.toString(SIZE), header(file, "Content-Length"));
        assertFalse(file.headers().toString().contains("CANARY-"));
        assertEquals("0", alarms(ids));
    }

    /** The Java client sees a cut only as a fault, as "fetch" does. */
    @Test
    void aChangeInALaterPartCutsTheAnswer() throws Exception {
        Ids ids = stored(original(SIZE));
        change(ids, 2_200_000);
        // The cut also ends the connection of this browser, so another one sends the next request.
        TestBrowser other = TestUnlock.openNew(users, users.add());

        List<JsonObject> log =
                LogLines.ofRequests(() -> {
                    assertThrows(IOException.class, () -> browser.download(pathOf(ids.document())));
                    // The log waits for a request with an answer.
                    assertRefused(404, "not_found", get(other, UUID.randomUUID()));
                });

        assertEquals(1, alarmsIn(log), log::toString);
        assertFalse(log.toString().contains(ids.document().toString()), log::toString);
        assertEquals("1", alarms(ids));
    }

    @Test
    void aChangeInTheFirstPartIsAnErrorAnswer() throws Exception {
        Ids ids = stored(original(SIZE));
        change(ids, 100);

        List<JsonObject> log =
                LogLines.ofRequests(
                        () -> assertRefused(500, "internal_error", get(ids.document())));

        assertEquals(1, alarmsIn(log), log::toString);
        assertEquals("1", alarms(ids));
    }

    @Test
    void aFaultOfTheStorageIsNoAlarm() throws Exception {
        Ids ids = stored(original(SIZE));
        storage.memory.fault = Optional.of(StoreFault.UNREACHABLE);

        assertRefused(503, "service_unavailable", get(ids.document()));

        assertEquals("0", alarms(ids));
    }

    /** A blocked file has a virus. */
    @Test
    void aBlockedFileIsRefused() throws Exception {
        Ids ids = users.asUser(sub, tx -> DocumentRows.add(tx, NAME, ReadingState.BLOCKED));

        assertRefused(409, "state_conflict", get(ids.document()));
    }

    @Test
    void theDocumentOfAnotherUserIsNotFound() throws Exception {
        Ids ids = stored(original(100));
        TestBrowser other = TestUnlock.openNew(users, users.add());

        assertRefused(404, "not_found", other.get(pathOf(ids.document())));
    }

    /** The lock comes after the file was opened and before its first part was read. */
    @Test
    void aStartedDownloadEndsAfterALock() throws Exception {
        byte[] original = original(SIZE);
        Ids ids = stored(original);
        storage.memory.reading = content -> TestFiles.during(content, this::lock);

        HttpResponse<byte[]> file = browser.download(pathOf(ids.document()));

        assertEquals(200, file.statusCode());
        assertArrayEquals(original, file.body());
        storage.memory.reading = UnaryOperator.identity();
        assertRefused(423, "vault_locked", get(ids.document()));
    }

    /** Else a slow browser would fill the memory with its file. */
    @Test
    void theServiceReadsNoFasterThanTheBrowser() throws Exception {
        byte[] original = original(40_000_000);
        Ids ids = stored(original);
        AtomicLong read = new AtomicLong();
        storage.memory.reading = content -> counted(content, read);

        try (SlowDownload download = new SlowDownload(browser, pathOf(ids.document()))) {
            SlowDownload.waitUntilTheWriterWaits();
            assertTrue(read.get() < original.length / 2, () -> "read " + read.get());

            assertArrayEquals(original, download.body());
        }
        assertTrue(read.get() > original.length);
    }

    private static InputStream counted(InputStream content, AtomicLong read) {
        return new FilterInputStream(content) {
            @Override
            public int read(byte[] target, int offset, int count) throws IOException {
                int got = super.read(target, offset, count);
                read.addAndGet(got);
                return got;
            }
        };
    }

    /** Sends a file as a page does. */
    private Ids stored(byte[] original) throws IOException, InterruptedException {
        UploadCall call = new UploadCall(browser);
        String upload =
                answer(
                                201,
                                call.announce(
                                        UploadCall.file(
                                                NAME + ".pdf", original.length, "application/pdf")))
                        .getString("id");
        String document =
                answer(200, call.put(upload, original)).getJsonArray("documentIds").getString(0);
        return new Ids(UUID.fromString(upload), UUID.fromString(document));
    }

    private static byte[] original(int size) throws IOException {
        try (InputStream content = TestFiles.pdf(size)) {
            return content.readAllBytes();
        }
    }

    private void change(Ids ids, int place) {
        ObjectName name = UploadRows.fileName(users, sub, ids.upload().toString());
        storage.memory.files.get(name)[place] ^= 1;
    }

    private void lock() {
        try {
            assertEquals(204, TestUnlock.lock(browser).statusCode());
        } catch (IOException | InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    private HttpResponse<String> get(UUID document) {
        return get(browser, document);
    }

    private static HttpResponse<String> get(TestBrowser browser, UUID document) {
        try {
            return browser.get(pathOf(document));
        } catch (IOException | InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String pathOf(UUID document) {
        return "/api/documents/" + document + "/content";
    }

    private static String header(HttpResponse<?> answer, String name) {
        return answer.headers().firstValue(name).orElseThrow();
    }

    private static long alarmsIn(List<JsonObject> log) {
        return log.stream()
                .filter(line -> "security_alarm".equals(line.getString("event")))
                .filter(line -> "object_changed".equals(line.getString("failureCode")))
                .count();
    }

    private String alarms(Ids ids) {
        return users.asUser(
                sub,
                tx ->
                        tx.one(
                                        ALARMS,
                                        statement -> statement.setObject(1, ids.document()),
                                        row -> row.getString(1))
                                .orElseThrow());
    }
}
