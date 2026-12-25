package docvault.service.account;

import static docvault.service.account.CreateOnceTest.made;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.PoolSettings;
import docvault.service.db.RowLocks;
import docvault.service.ops.TestCertificate;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.net.http.HttpResponse;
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
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** Two create requests with one key at the same time, for example after a double click. */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers("NFR-12")
class CreateAtTheSameTimeTest {

    private static final int ROUNDS = 10;
    private static final Duration LIMIT = Duration.ofSeconds(30);
    private static final String BODY = "{\"name\": \"TEST-name\"}";

    private static TestUsers users;

    @Inject OnceProbe probe;

    @BeforeAll
    static void connectToTheDatabase() {
        users = new TestUsers();
    }

    @AfterAll
    static void deleteTheUsers() {
        users.close();
    }

    @AfterEach
    void takeTheStopAway() {
        probe.inTheMiddle(() -> {});
    }

    @Test
    void twoRequestsMakeOneRecord() throws Exception {
        CyclicBarrier start = new CyclicBarrier(2);
        try (ExecutorService threads = Executors.newFixedThreadPool(2)) {
            for (int round = 0; round < ROUNDS; round++) {
                String sub = users.add();
                UUID key = UUID.randomUUID();
                int before = probe.made();
                List<Future<HttpResponse<String>>> answers = new ArrayList<>();
                for (CreateCall call : List.of(CreateCall.of(sub), CreateCall.of(sub))) {
                    answers.add(
                            threads.submit(() -> {
                                start.await(LIMIT.toSeconds(), TimeUnit.SECONDS);
                                return call.send(key, BODY);
                            }));
                }

                String id = made(1, answers.getFirst().get());
                assertEquals(id, made(1, answers.getLast().get()));
                assertEquals(before + 1, probe.made());
                assertEquals(1, users.keysOf(sub).size());
            }
        }
    }

    /** The order that the test above only meets by chance. */
    @Test
    void theSecondRequestWaitsAndGetsTheFirstRecord() throws Exception {
        int before = probe.made();

        List<HttpResponse<String>> answers = whileTheFirstOneStops(() -> {});

        assertEquals(made(1, answers.getFirst()), made(1, answers.getLast()));
        assertEquals(before + 1, probe.made());
    }

    @Test
    void theSecondRequestMakesTheRecordWhenTheFirstOneFails() throws Exception {
        int before = probe.made();

        List<HttpResponse<String>> answers =
                whileTheFirstOneStops(() -> {
                    throw new Refusal(ErrorCode.STATE_CONFLICT);
                });

        assertEquals(409, answers.getFirst().statusCode());
        made(1, answers.getLast());
        assertEquals(before + 2, probe.made());
    }

    /**
     * The first request has made its record and its transaction still runs, until the database says
     * that the second one waits.
     *
     * @param end what the first transaction does then. The second one does not stop
     */
    private List<HttpResponse<String>> whileTheFirstOneStops(Runnable end) throws Exception {
        String sub = users.add();
        UUID key = UUID.randomUUID();
        CreateCall first = CreateCall.of(sub);
        CreateCall second = CreateCall.of(sub);
        CountDownLatch made = new CountDownLatch(1);
        CountDownLatch waits = new CountDownLatch(1);
        probe.inTheMiddle(() -> {
            probe.inTheMiddle(() -> {});
            made.countDown();
            assertTrue(isOver(waits));
            end.run();
        });

        try (ExecutorService threads = Executors.newFixedThreadPool(2)) {
            Future<HttpResponse<String>> one = threads.submit(() -> first.send(key, BODY));
            assertTrue(isOver(made));
            Future<HttpResponse<String>> two = threads.submit(() -> second.send(key, BODY));
            try {
                waitUntilOneWaits();
            } finally {
                waits.countDown();
            }
            return List.of(one.get(), two.get());
        }
    }

    private static void waitUntilOneWaits() throws Exception {
        Instant end = Instant.now().plus(LIMIT);
        while (RowLocks.waiting() == 0) {
            assertTrue(Instant.now().isBefore(end), "nobody waits for the first request");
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
