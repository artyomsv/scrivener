package docvault.service.document;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.account.TestBrowser;
import docvault.service.account.TestUsers;
import docvault.service.db.PoolSettings;
import docvault.service.document.DocumentRows.Ids;
import docvault.service.job.UsedMemory;
import docvault.service.ops.TestCertificate;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.storage.TestStorage;
import docvault.service.vault.TestUnlock;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.Vertx;
import jakarta.inject.Inject;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.UnaryOperator;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;

/** How much of an original the service holds for slow browsers (docs/spec/05, section 4). */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-32", "NFR-24"})
class OriginalDownloadMemoryTest {

    private static final int REPEATS = 100;

    /** The largest file (L11). */
    private static final int LARGEST = 50_000_000;

    private static final int BROWSERS = 8;

    /** Of one download. */
    private static final long LIMIT = 8L * 1024 * 1024;

    private static TestUsers users;

    @Inject OpenVaults vaults;
    @Inject TestStorage storage;

    private final AtomicLong read = new AtomicLong();
    private final CountDownLatch opened = new CountDownLatch(BROWSERS);
    private final CountDownLatch free = new CountDownLatch(1);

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
        browser = TestUnlock.openNew(users, users.add());
    }

    @AfterEach
    void closeTheVaults() {
        free.countDown();
        storage.memory.reading = UnaryOperator.identity();
        Originals.forgetLarge(storage.memory);
        TestPlaces.free(vaults);
    }

    /**
     * The sockets take some MB of the limit: 64 KiB in the browser, and max 4 MiB on the side of
     * the service, the default of Linux. About 3 MB were measured in all.
     */
    @RepeatedTest(REPEATS)
    void theServiceReadsNoFasterThanTheBrowser() throws Exception {
        byte[] original = Originals.original(LARGEST);
        Ids ids = Originals.stored(browser, original);
        storage.memory.reading = this::counted;

        try (SlowDownload download = new SlowDownload(browser, Originals.pathOf(ids.document()))) {
            SlowDownload.waitUntilTheWriterWaits();
            System.out.println("TRIAL one read " + read.get());
            assertTrue(read.get() <= LIMIT, () -> "read " + read.get());

            assertArrayEquals(original, download.body());
        }
        assertTrue(read.get() > LARGEST);
    }

    /**
     * The threads of the connections stand still, so no socket takes a byte and all that was read
     * is in the memory of the service.
     */
    @RepeatedTest(REPEATS)
    void eightDownloadsHoldLittleWhileTheirConnectionsTakeNothing() throws Exception {
        Ids ids = Originals.stored(browser, Originals.original(LARGEST));
        storage.memory.reading = content -> counted(untilAllAreOpen(content));
        UsedMemory memory = new UsedMemory();

        List<SlowDownload> downloads = new ArrayList<>();
        try {
            // All connect first: a thread that stands still would answer no new connection.
            for (int i = 0; i < BROWSERS; i++) {
                downloads.add(new SlowDownload());
            }
            for (SlowDownload download : downloads) {
                download.request(browser, Originals.pathOf(ids.document()));
            }
            SlowDownload.waitUntilTheWritersWaitForTheirTurn(BROWSERS);
            memory.look();
            System.out.println("TRIAL eight read " + read.get() + " held " + memory.most());

            assertTrue(read.get() <= BROWSERS * LIMIT, () -> "read " + read.get());
            assertTrue(memory.most() <= BROWSERS * LIMIT, () -> "held " + memory.most());
        } finally {
            free.countDown();
            for (SlowDownload download : downloads) {
                download.close();
            }
        }
    }

    /** Then the thread of this connection stands still until the test ends. */
    private InputStream untilAllAreOpen(InputStream content) {
        opened.countDown();
        await(opened);
        Vertx.currentContext().runOnContext(ignored -> await(free));
        return content;
    }

    private static void await(CountDownLatch latch) {
        try {
            assertTrue(latch.await(1, TimeUnit.MINUTES), "the test does not go on");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private InputStream counted(InputStream content) {
        return new FilterInputStream(content) {
            @Override
            public int read(byte[] target, int offset, int count) throws IOException {
                int got = super.read(target, offset, count);
                read.addAndGet(Math.max(got, 0));
                return got;
            }
        };
    }
}
