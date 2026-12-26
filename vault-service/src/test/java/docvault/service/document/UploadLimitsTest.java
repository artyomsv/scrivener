package docvault.service.document;

import static docvault.service.document.UploadCall.PDF;
import static docvault.service.document.UploadCall.answer;
import static docvault.service.document.UploadCall.assertRefused;
import static docvault.service.document.UploadCall.file;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.crypto.PaddingFrame;
import docvault.service.account.TestUsers;
import docvault.service.db.Binder;
import docvault.service.db.PoolSettings;
import docvault.service.db.RowLocks;
import docvault.service.db.Tx;
import docvault.service.db.Work;
import docvault.service.ops.TestCertificate;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.vault.TestUnlock;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.io.IOException;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * The limits L11, L13, L15 and L16 of an announcement, each at the limit and one over it, and also
 * when the last place goes at the same time.
 */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-20", "NFR-24", "NFR-57"})
class UploadLimitsTest {

    /** The limits that count rows. */
    enum Limit {
        L13("too_many_files") {
            @Override
            int fill(Tx tx) {
                return FilledVault.addPlans(tx, 99);
            }

            @Override
            int takeTheLastPlace(Tx tx) {
                return FilledVault.addPlans(tx, 1);
            }
        },
        L15("vault_full") {
            @Override
            int fill(Tx tx) {
                return FilledVault.addFile(
                        tx, "UPLOAD_FILE", "STORED", 5_000_000_000L - PaddingFrame.sizeFor(1));
            }

            @Override
            int takeTheLastPlace(Tx tx) {
                return FilledVault.addFile(tx, "UPLOAD_FILE", "STORED", 1);
            }
        },
        L16("vault_full") {
            @Override
            int fill(Tx tx) {
                return FilledVault.addDocuments(tx, 4_999);
            }

            @Override
            int takeTheLastPlace(Tx tx) {
                return FilledVault.addDocuments(tx, 1);
            }
        };

        private final String code;

        Limit(String code) {
            this.code = code;
        }

        /** Leaves room for one file of one byte. */
        abstract int fill(Tx tx);

        abstract int takeTheLastPlace(Tx tx);
    }

    private static final Duration LIMIT = Duration.ofSeconds(30);

    /** The lock of the service. */
    private static final String LOCK = "SELECT id::text FROM vault.vault FOR NO KEY UPDATE";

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

    @Test
    void theLargestFileComesInAndOneByteMoreDoesNot() throws Exception {
        answer(201, browser.announce(file("TEST-a", 50_000_000, PDF)));
        assertRefused(413, "file_too_large", browser.announce(file("TEST-a", 50_000_001, PDF)));

        assertEquals("1 1 1 1", counts());
    }

    @ParameterizedTest
    @EnumSource
    void theLastPlaceIsFreeAndThenNoneIs(Limit limit) throws Exception {
        users.asUser(sub, limit::fill);
        answer(201, browser.announce());
        String full = counts();

        if (limit == Limit.L15) {
            // The file itself takes no space before its content comes.
            users.asUser(sub, limit::takeTheLastPlace);
        }
        assertRefused(422, limit.code, browser.announce());

        assertEquals(full, counts());
    }

    /** One byte more than L15 is over it, also when it is only padding. */
    @Test
    void theSizeOfAFileCountsWithItsPadding() throws Exception {
        users.asUser(sub, Limit.L15::fill);
        long next = 1;
        while (PaddingFrame.sizeFor(next) == PaddingFrame.sizeFor(1)) {
            next++;
        }

        assertRefused(422, "vault_full", browser.announce(file("TEST-a", next, PDF)));
        answer(201, browser.announce(file("TEST-a", next - 1, PDF)));
    }

    /** Page images, and a file that nobody has ended, are no original files. */
    @Test
    void onlyCompleteOriginalFilesCount() throws Exception {
        users.asUser(sub, tx -> FilledVault.addFile(tx, "PAGE_IMAGE", "STORED", 5_000_000_000L));
        users.asUser(sub, tx -> FilledVault.addFile(tx, "UPLOAD_FILE", "WRITING", 5_000_000_000L));

        answer(201, browser.announce());
    }

    /** An upload whose content came has no plan any more. */
    @Test
    void aCancelledPlanGivesItsPlaceBack() throws Exception {
        users.asUser(sub, tx -> FilledVault.addPlans(tx, 100));
        assertRefused(422, "too_many_files", browser.announce());

        users.asUser(
                sub,
                tx ->
                        tx.update(
                                """
                                UPDATE vault.deletion_task
                                   SET state = 'CANCELLED', finished_at = now()
                                 WHERE id = (SELECT id FROM vault.deletion_task LIMIT 1)
                                """,
                                Binder.NONE));

        answer(201, browser.announce());
    }

    @Test
    void theFilesOfAnotherUserDoNotCount() throws Exception {
        String other = users.add();
        TestUnlock.openNew(users, other);
        for (Limit limit : Limit.values()) {
            users.asUser(other, limit::fill);
            users.asUser(other, limit::takeTheLastPlace);
        }

        answer(201, browser.announce());
    }

    /**
     * The other one is not committed yet when the request comes, so it counts only after a wait.
     */
    @ParameterizedTest
    @EnumSource
    void theLastPlaceThatGoesAtTheSameTimeIsSeen(Limit limit) throws Exception {
        users.asUser(sub, limit::fill);

        List<HttpResponse<String>> answers = sendWhileThisRuns(limit::takeTheLastPlace, 1);

        assertRefused(422, limit.code, answers.getFirst());
    }

    @Test
    void ofTwoAnnouncementsForTheLastPlaceOneComesIn() throws Exception {
        users.asUser(sub, Limit.L13::fill);

        List<HttpResponse<String>> answers = sendWhileThisRuns(tx -> 0, 2);

        assertEquals(
                List.of(201, 422),
                answers.stream().map(HttpResponse::statusCode).sorted().toList());
        assertEquals("1 1 100 1", counts());
    }

    /**
     * Holds the row of the vault on a second connection and does this work. It commits only when
     * each request waits or has its answer.
     */
    private List<HttpResponse<String>> sendWhileThisRuns(Work<Integer> work, int requests)
            throws Exception {
        try (ExecutorService threads = Executors.newFixedThreadPool(requests)) {
            List<Future<HttpResponse<String>>> sent =
                    users.asUser(
                            sub,
                            tx -> {
                                tx.list(LOCK, Binder.NONE, row -> row.getString(1));
                                work.in(tx);
                                List<Future<HttpResponse<String>>> started = new ArrayList<>();
                                for (int number = 0; number < requests; number++) {
                                    Callable<HttpResponse<String>> request = browser::announce;
                                    started.add(threads.submit(request));
                                }
                                waitFor(started);
                                return started;
                            });
            List<HttpResponse<String>> answers = new ArrayList<>();
            for (Future<HttpResponse<String>> answer : sent) {
                answers.add(answer.get());
            }
            return answers;
        }
    }

    /**
     * Each question runs a program in the container of the database, so this is no busy loop. A
     * request that does not wait ends, and then its answer shows the fault.
     */
    private static void waitFor(List<Future<HttpResponse<String>>> requests) {
        Instant end = Instant.now().plus(LIMIT);
        try {
            while (RowLocks.waiting() + requests.stream().filter(Future::isDone).count()
                    < requests.size()) {
                assertTrue(Instant.now().isBefore(end), "a request neither waits nor ends");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private String counts() {
        return FilledVault.counts(users, sub);
    }
}
