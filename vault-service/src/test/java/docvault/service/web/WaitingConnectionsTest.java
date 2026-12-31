package docvault.service.web;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.PoolSettings;
import docvault.service.job.UsedMemory;
import docvault.service.ops.TestCertificate;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.io.IOException;
import java.net.Socket;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * L86: how many connections wait for their end after a refused body. The callers have no login and
 * use a path that has no request rate in "web".
 */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"NFR-17", "NFR-24"})
class WaitingConnectionsTest {

    private static final int MOST = 200;

    private static final long SIZE = 5_000_000;

    private static final long MOST_MEMORY = 128L * 1024 * 1024;

    /** The answer of a logout from another site comes before the login check. */
    private static final String HEAD =
            "GET /api/auth/logout HTTP/1.1\r\nHost: localhost\r\nSec-Fetch-Site: cross-site\r\n"
                    + "Content-Length: "
                    + SIZE
                    + "\r\n\r\n";

    @Inject PublicCopy server;

    @BeforeEach
    void start() throws Exception {
        // Another test class can have left some, for max 2 seconds.
        awaitNobody();
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop();
    }

    @Test
    void oneMoreThanTheMostIsClosedAtOnceAndTheOthersCanReadTheirAnswer() throws Exception {
        CountDownLatch answers = new CountDownLatch(MOST);
        List<Future<LongBody.Seen>> calls = new ArrayList<>();
        try (ExecutorService callers = Executors.newVirtualThreadPerTaskExecutor()) {
            try {
                UsedMemory memory = new UsedMemory();
                for (int i = 0; i < MOST; i++) {
                    calls.add(
                            callers.submit(() ->
                                    LongBody.send(server.open(), HEAD, SIZE, answers::countDown)));
                }
                assertTrue(answers.await(60, TimeUnit.SECONDS), () -> "missing: " + answers);
                server.timers().await(MOST);
                assertEquals(MOST, LateClose.waiting());
                memory.look();
                assertTrue(memory.most() < MOST_MEMORY, () -> "bytes: " + memory.most());

                // It ends only when the service has closed the connection.
                Future<LongBody.Seen> last =
                        callers.submit(() -> LongBody.send(server.open(), HEAD, SIZE));
                assertDoesNotThrow(
                        () -> last.get(20, TimeUnit.SECONDS), "the last one is not closed at once");

                assertEquals(MOST, server.timers().count(), "the last one got a timer");
                assertEquals(MOST, LateClose.waiting());
                assertTrue(calls.stream().noneMatch(Future::isDone), "one of the others is closed");
            } finally {
                server.timers().fire();
            }
            for (Future<LongBody.Seen> call : calls) {
                assertRefused(call.get().answer());
            }
        }
        awaitNobody();
    }

    @Test
    void aCallerThatGoesGivesItsPlaceBack() throws Exception {
        try (Socket socket = server.open()) {
            waitForTheEnd(socket);
        }

        awaitNobody();
    }

    @Test
    void aStopOfThePublicPortEndsTheWait() throws Exception {
        try (Socket socket = server.open()) {
            waitForTheEnd(socket);

            server.stop();

            assertEquals(-1, socket.getInputStream().read());
            awaitNobody();
        }
    }

    /** The body never comes, so the service has to wait for the caller. */
    private void waitForTheEnd(Socket socket) throws IOException, InterruptedException {
        TestApi.write(socket, HEAD);
        byte[] part = new byte[4096];
        int count = socket.getInputStream().read(part);
        assertTrue(count > 0, "no answer");
        assertRefused(new String(part, 0, count, UTF_8));
        server.timers().await(1);
        assertEquals(1, LateClose.waiting());
    }

    private static void assertRefused(String answer) {
        assertTrue(answer.startsWith("HTTP/1.1 403 "), answer);
        assertTrue(answer.contains("\"code\":\"origin_refused\""), answer);
        assertTrue(answer.contains("connection: close"), answer);
    }

    private static void awaitNobody() throws InterruptedException {
        Instant end = Instant.now().plus(Duration.ofSeconds(10));
        while (LateClose.waiting() > 0) {
            assertTrue(Instant.now().isBefore(end), () -> "waiting: " + LateClose.waiting());
            Thread.sleep(20);
        }
    }
}
