package docvault.service.account;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.account.dao.UserDao;
import docvault.service.db.OneConnection;
import docvault.service.db.PoolSettings;
import docvault.service.db.RowLocks;
import docvault.service.ops.TestCertificate;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonObject;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** Two first calls of GET /api/me at the same time, for example from two tabs. */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-01", "NFR-11"})
class FirstCallTest {

    private static final int ROUNDS = 10;
    private static final Duration LIMIT = Duration.ofSeconds(30);

    private static TestUsers users;

    @BeforeAll
    static void connectToTheDatabase() {
        users = new TestUsers();
    }

    @AfterAll
    static void deleteTheUsers() {
        users.close();
    }

    @Test
    void twoCallsAtTheSameTimeMakeOneRow() throws Exception {
        CyclicBarrier start = new CyclicBarrier(2);
        try (ExecutorService threads = Executors.newFixedThreadPool(2)) {
            for (int round = 0; round < ROUNDS; round++) {
                String sub = users.add();
                List<Future<JsonObject>> answers = new ArrayList<>();
                for (TestBrowser browser : List.of(logIn(sub), logIn(sub))) {
                    answers.add(
                            threads.submit(() -> {
                                start.await();
                                return browser.me();
                            }));
                }

                for (Future<JsonObject> answer : answers) {
                    assertEquals("NO_VAULT", answer.get().getString("appState"));
                }
                assertEquals(List.of("en ACTIVE"), users.rowsOf(sub));
            }
        }
    }

    /**
     * The order that the test above only meets by chance: the other call has made its row, but its
     * transaction still runs.
     */
    @Test
    void aCallWaitsForTheOtherOneAndTakesItsRow() throws Exception {
        String sub = users.add();
        TestBrowser browser = logIn(sub);
        LogUserId other = new LogUserId(UUID.randomUUID());
        CountDownLatch made = new CountDownLatch(1);
        CountDownLatch end = new CountDownLatch(1);

        try (OneConnection connection = new OneConnection();
                ExecutorService threads = Executors.newFixedThreadPool(2)) {
            Future<Boolean> first =
                    threads.submit(() ->
                            connection.asUser(
                                    sub,
                                    tx -> {
                                        new UserDao().create(tx, other);
                                        made.countDown();
                                        return isOver(end);
                                    }));
            assertTrue(isOver(made));
            Future<JsonObject> second = threads.submit(browser::me);
            try {
                waitUntilOneWaits();
            } finally {
                end.countDown();
            }

            assertTrue(first.get());
            assertEquals("NO_VAULT", second.get().getString("appState"));
        }
        assertEquals(List.of("en ACTIVE"), users.rowsOf(sub));
        assertEquals(other.value().toString(), users.logUserIdOf(sub));
    }

    private static TestBrowser logIn(String sub) throws Exception {
        return TestBrowser.open().logIn(TestBrowser.person(sub, "TEST-sid"), "");
    }

    private static void waitUntilOneWaits() throws Exception {
        Instant end = Instant.now().plus(LIMIT);
        while (RowLocks.waiting() == 0) {
            assertTrue(Instant.now().isBefore(end), "nobody waits for the first call");
            Thread.sleep(50);
        }
    }

    private static boolean isOver(CountDownLatch latch) {
        try {
            return latch.await(LIMIT.toSeconds(), TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }
}
