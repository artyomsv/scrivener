package docvault.service.document;

import static docvault.service.document.UploadCall.assertRefused;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import docvault.arch.Covers;
import docvault.service.account.TestBrowser;
import docvault.service.account.TestUsers;
import docvault.service.db.AppFaults;
import docvault.service.db.Binder;
import docvault.service.db.ChangeSink;
import docvault.service.db.PoolSettings;
import docvault.service.db.Pools;
import docvault.service.db.SignedInUser;
import docvault.service.db.Sql;
import docvault.service.document.DocumentRows.Ids;
import docvault.service.document.UploadContentV1.ReadingState;
import docvault.service.ops.TestCertificate;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.storage.TestStorage;
import docvault.service.vault.TestUnlock;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusMock;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.io.IOException;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.UnaryOperator;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * The line DOCUMENT_OPENED for the download of an original (docs/spec/05, section 4). A person sees
 * on the page Activity who took a file, also when nobody opened its document before.
 */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-10", "FR-32"})
class DownloadLineTest {

    private static final int SIZE = 2_500_000;

    /** More than all buffers between the service and the browser hold. */
    private static final int LARGE = 30_000_000;

    private static final String NONE = "0 in 0";
    private static final String ONE = "1 in 1";

    /** The whole lines of this user, so a name in any column is found. */
    private static final String LINES =
            """
            SELECT l::text FROM audit.access_log l
             WHERE action = 'DOCUMENT_OPENED'
               AND log_user_id = (SELECT log_user_id FROM vault.app_user
                                   WHERE sub = current_setting('docvault.sub'))
            """;

    /** Each row that a deletion holds. */
    private static final String HOLD =
            """
            SELECT k.id::text
              FROM vault.vault v
              JOIN vault.upload u ON u.vault_id = v.id
              JOIN vault.document d ON d.upload_id = u.id
              JOIN vault.data_key k ON k.vault_id = v.id
               FOR NO KEY UPDATE
            """;

    private static TestUsers users;

    @Inject OpenVaults vaults;
    @Inject TestStorage storage;
    @Inject Sql sql;
    @Inject Pools pools;
    @Inject SignedInUser signedIn;
    @Inject ChangeSink changes;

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
        Originals.forgetLarge(storage.memory);
        TestPlaces.free(vaults);
    }

    @Test
    void aDownloadWritesOneLineWithTheIdAndWithoutTheName() throws Exception {
        Ids ids = Originals.stored(browser, Originals.original(SIZE));
        assertEquals(NONE, opened(ids));

        assertEquals(200, download(ids));

        assertEquals(ONE, opened(ids));
        List<String> lines =
                users.asUser(sub, tx -> tx.list(LINES, Binder.NONE, row -> row.getString(1)));
        assertEquals(1, lines.size(), lines::toString);
        assertEquals(
                List.of(),
                lines.stream()
                        .filter(line -> line.contains("CANARY") || line.contains(".pdf"))
                        .toList());
    }

    /** The answer has the size of the file and no byte of it. It counts as the opening. */
    @Test
    void theQuestionForTheHeadersWritesTheLineToo() throws Exception {
        Ids ids = Originals.stored(browser, Originals.original(SIZE));

        HttpResponse<String> head = browser.send("HEAD", Originals.pathOf(ids.document()), "");

        assertEquals(200, head.statusCode());
        assertEquals("", head.body());
        assertEquals(ONE, opened(ids));
        assertEquals(200, download(ids));
        assertEquals(ONE, opened(ids));
    }

    /** The rule of GET /api/documents/{documentId}: once for a document and a session. */
    @Test
    void anotherSessionWritesItsOwnLine() throws Exception {
        Ids read = Originals.stored(browser, Originals.original(100));
        Ids taken = Originals.stored(browser, Originals.original(100));

        assertEquals(200, new ReadCall(browser).document(read.document()).statusCode());
        assertEquals(200, download(read));
        assertEquals(200, download(taken));
        assertEquals(200, download(taken));
        assertEquals(200, new ReadCall(browser).document(taken.document()).statusCode());
        assertEquals(List.of(ONE, ONE), List.of(opened(read), opened(taken)));

        TestUnlock.open(users, sub, browser);
        assertEquals(200, download(taken));
        assertEquals(List.of(ONE, "2 in 2"), List.of(opened(read), opened(taken)));
    }

    @Test
    void aRefusedDownloadWritesNoLine() throws Exception {
        Ids blocked =
                users.asUser(
                        sub,
                        tx -> DocumentRows.addWithFile(tx, storage.memory, ReadingState.BLOCKED));
        Ids withoutFile = users.asUser(sub, DocumentRows::add);
        Ids locked = Originals.stored(browser, Originals.original(100));

        assertRefused(409, "state_conflict", get(browser, blocked));
        assertRefused(404, "not_found", get(browser, withoutFile));
        TestUnlock.lock(browser);
        assertRefused(423, "vault_locked", get(browser, locked));

        assertEquals(
                List.of(NONE, NONE, NONE),
                List.of(opened(blocked), opened(withoutFile), opened(locked)));
    }

    @Test
    void anotherUserGetsNoFileAndNoLine() throws Exception {
        Ids ids = Originals.stored(browser, Originals.original(100));
        String otherSub = users.add();
        TestBrowser other = TestUnlock.openNew(users, otherSub);

        assertRefused(404, "not_found", get(other, ids));

        assertEquals(NONE, opened(ids));
        assertEquals(NONE, Originals.opened(users, otherSub, ids.document()));
    }

    /** The order is the point: the line first, and only then the file. */
    @Test
    void withoutALineNobodyGetsAByte() throws Exception {
        Ids ids = Originals.stored(browser, Originals.original(SIZE));
        List<String> linesAtTheFile = new CopyOnWriteArrayList<>();
        storage.memory.reading =
                content -> {
                    linesAtTheFile.add(opened(ids));
                    return content;
                };
        AppFaults faults = new AppFaults();
        QuarkusMock.installMockForInstance(faults.sql(pools, signedIn, changes), sql);

        faults.failAt("INSERT INTO audit.access_log");
        assertRefused(500, "internal_error", get(browser, ids));
        assertEquals(List.of(), linesAtTheFile);
        assertEquals(NONE, opened(ids));

        faults.heal();
        assertEquals(200, download(ids));
        assertEquals(List.of(ONE), linesAtTheFile);
    }

    @Test
    void manyDownloadsAtOnceAllGetTheirFile() throws Exception {
        List<Ids> all = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            all.add(Originals.stored(browser, Originals.original(100)));
        }
        List<Callable<Integer>> requests = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            Ids ids = all.get(i % all.size());
            requests.add(() -> download(ids));
        }

        try (ExecutorService threads = Executors.newFixedThreadPool(requests.size())) {
            for (Future<Integer> status : threads.invokeAll(requests)) {
                assertEquals(200, status.get());
            }
        }

        assertEquals(List.of(ONE, ONE, ONE), all.stream().map(this::opened).toList());
    }

    /** A transaction that waits for a row gives up before this one ends, and is no 200. */
    @Test
    void aDownloadWaitsForNoRowOfADeletion() throws Exception {
        Ids ids = Originals.stored(browser, Originals.original(100));

        int status =
                users.asUser(
                        sub,
                        tx -> {
                            assertNotEquals(
                                    List.of(), tx.list(HOLD, Binder.NONE, row -> row.getString(1)));
                            return download(ids);
                        });

        assertEquals(200, status);
        assertEquals(ONE, opened(ids));
    }

    /** The browser has the first bytes and takes no more, so the file is on its way for long. */
    @Test
    void aDeletionWaitsForNoDownload() throws Exception {
        byte[] original = Originals.original(LARGE);
        Ids ids = Originals.stored(browser, original);

        try (SlowDownload download = new SlowDownload(browser, Originals.pathOf(ids.document()))) {
            SlowDownload.waitUntilTheWriterWaits();
            String upload = ids.upload().toString();
            assertEquals(204, new UploadCall(browser).deleteUpload(upload, 2, 1).statusCode());

            assertArrayEquals(original, download.body());
        }

        assertEquals(ONE, opened(ids));
        assertRefused(404, "not_found", get(browser, ids));
    }

    private int download(Ids ids) {
        try {
            return browser.download(Originals.pathOf(ids.document())).statusCode();
        } catch (IOException | InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    private static HttpResponse<String> get(TestBrowser browser, Ids ids)
            throws IOException, InterruptedException {
        return browser.get(Originals.pathOf(ids.document()));
    }

    private String opened(Ids ids) {
        UUID document = ids.document();
        return Originals.opened(users, sub, document);
    }
}
