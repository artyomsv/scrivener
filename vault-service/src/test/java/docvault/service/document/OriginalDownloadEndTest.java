package docvault.service.document;

import static docvault.service.document.UploadCall.assertRefused;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.account.TestBrowser;
import docvault.service.account.TestUsers;
import docvault.service.db.PoolSettings;
import docvault.service.document.DocumentRows.Ids;
import docvault.service.log.LogLines;
import docvault.service.ops.TestCertificate;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.storage.TestStorage;
import docvault.service.storage.WatchedFiles;
import docvault.service.vault.TestUnlock;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonObject;
import jakarta.inject.Inject;
import java.io.IOException;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.function.UnaryOperator;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;

/**
 * How a download of an original ends. Each end closes the file of S3: one that stays open holds one
 * of the connections to S3. And S3 that goes away in the middle is no changed file.
 */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-10", "FR-32"})
class OriginalDownloadEndTest {

    private static final int REPEATS = 100;

    /** Three locked parts, so a fault can come after the first bytes of the answer. */
    private static final int SIZE = 2_500_000;

    /** In the third locked part. */
    private static final int LATE = 2_200_000;

    private static final Duration LIMIT = Duration.ofSeconds(10);

    private static TestUsers users;

    @Inject OpenVaults vaults;
    @Inject TestStorage storage;

    private final WatchedFiles files = new WatchedFiles();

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
        storage.memory.reading = files::watch;
    }

    @AfterEach
    void closeTheVaults() {
        storage.memory.reading = UnaryOperator.identity();
        Originals.forgetLarge(storage.memory);
        TestPlaces.free(vaults);
    }

    @Test
    void theFileOfTheStorageIsClosedAfterAGoodEnd() throws Exception {
        Ids ids = Originals.stored(browser, Originals.original(SIZE));

        assertEquals(200, browser.download(Originals.pathOf(ids.document())).statusCode());

        assertTheFileIsClosed();
    }

    /** A fault of S3 after the first bytes: the answer is cut, and nobody gets an alarm. */
    @Test
    void aFaultOfTheStorageInALaterPartCutsWithoutAnAlarm() throws Exception {
        Ids ids = Originals.stored(browser, Originals.original(SIZE));
        storage.memory.reading = content -> files.watch(WatchedFiles.brokenAfter(content, LATE));
        // The cut also ends the connection of this browser, so another one sends the next request.
        TestBrowser other = TestUnlock.openNew(users, users.add());

        List<JsonObject> log =
                LogLines.ofRequests(() -> {
                    assertThrows(
                            IOException.class,
                            () -> browser.download(Originals.pathOf(ids.document())));
                    // The log waits for a request with an answer.
                    assertRefused(404, "not_found", get(other, UUID.randomUUID()));
                });

        assertEquals(0, Originals.alarmsIn(log), log::toString);
        assertEquals("0", Originals.alarms(users, sub, ids));
        assertTheFileIsClosed();
    }

    @Test
    void theFileOfTheStorageIsClosedAfterAChangeInALaterPart() throws Exception {
        Ids ids = Originals.stored(browser, Originals.original(SIZE));
        Originals.change(storage.memory, users, sub, ids, LATE);

        assertThrows(IOException.class, () -> browser.download(Originals.pathOf(ids.document())));

        assertTheFileIsClosed();
    }

    @Test
    void theFileOfTheStorageIsClosedAfterAChangeInTheFirstPart() throws Exception {
        Ids ids = Originals.stored(browser, Originals.original(SIZE));
        Originals.change(storage.memory, users, sub, ids, 100);

        assertRefused(500, "internal_error", get(browser, ids.document()));

        assertTheFileIsClosed();
    }

    /** The browser goes away while the service waits for it. */
    @RepeatedTest(REPEATS)
    void theFileOfTheStorageIsClosedWhenTheBrowserGoesAway() throws Exception {
        Ids ids = Originals.stored(browser, Originals.original(40_000_000));

        SlowDownload download = new SlowDownload(browser, Originals.pathOf(ids.document()));
        try {
            SlowDownload.waitUntilTheWriterWaits();
            assertEquals(1, files.open());
        } finally {
            download.close();
        }

        assertTheFileIsClosed();
    }

    /** The service closes it after the end of the answer, so this waits a short time. */
    private void assertTheFileIsClosed() throws InterruptedException {
        assertEquals(1, files.opened(), "the download opens the file once");
        Instant end = Instant.now().plus(LIMIT);
        while (files.open() > 0) {
            assertTrue(Instant.now().isBefore(end), "the file of the storage stays open");
            Thread.sleep(20);
        }
    }

    private static HttpResponse<String> get(TestBrowser browser, UUID document) {
        try {
            return browser.get(Originals.pathOf(document));
        } catch (IOException | InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }
}
