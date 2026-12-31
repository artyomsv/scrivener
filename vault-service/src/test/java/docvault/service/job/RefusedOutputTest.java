package docvault.service.job;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.PoolSettings;
import docvault.service.ops.TestCertificate;
import docvault.service.web.ErrorCode;
import docvault.service.web.LongBody;
import docvault.service.web.Refusal;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.Vertx;
import jakarta.inject.Inject;
import java.io.IOException;
import java.io.OutputStream;
import java.net.Socket;
import java.time.Duration;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** A sandbox that sends a large file which the service does not take, or not to its end. */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers("NFR-66")
class RefusedOutputTest {

    private static final long LARGE = 50_000_000;

    /** Too large to be dropped, if the service had not read it. */
    private static final int SLOW = 400_000;

    @Inject TestServer server;
    @Inject Vertx vertx;

    /** The threads that took a call. */
    private final BlockingQueue<Thread> threads = new LinkedBlockingQueue<>();

    private CountedTimers timers;
    private boolean stopped;

    private void startRefusing() {
        start(
                call -> {
                    threads.add(Thread.currentThread());
                    throw new Refusal(ErrorCode.ROLE_MISSING);
                },
                TestServer::answer);
    }

    private void start(CallerCheck check, InternalHandler handler) {
        timers = new CountedTimers(vertx);
        server.start(timers.vertx(), check, handler);
    }

    @AfterEach
    void stop() {
        if (!stopped) {
            server.stop();
        }
    }

    @Test
    void theSandboxCanReadTheAnswerAndSendsOnlyAPart() throws Exception {
        startRefusing();

        LongBody.Seen seen = LongBody.send(server.connect(), head(), LARGE);

        assertRefused(seen.answer());
        assertEndsLater(seen);
    }

    /** Else the sandbox takes the connection for its next request, which then gets lost. */
    @Test
    void aGoodAnswerBeforeTheEndOfTheBodyEndsTheConnectionToo() throws Exception {
        start(TestServer.EACH_CALLER, TestServer::answer);

        LongBody.Seen seen = LongBody.send(server.connect(), head(), LARGE);

        assertAnswered(seen.answer());
        assertEndsLater(seen);
    }

    /** Else the connection stays up to its idle time of 60 seconds. */
    @Test
    void aFaultAfterTheAnswerEndsTheConnectionToo() throws Exception {
        start(
                TestServer.EACH_CALLER,
                call -> {
                    TestServer.answer(call);
                    throw new IllegalStateException("CANARY-message");
                });

        LongBody.Seen seen = LongBody.send(server.connect(), head(), LARGE);

        assertAnswered(seen.answer());
        assertEndsLater(seen);
    }

    /** It needs longer than a refused body may, and the connection takes the next one too. */
    @Test
    void aSlowGoodBodyIsReadToItsEndAndKeepsItsConnection() throws Exception {
        byte[] part = new byte[SLOW / 4];
        start(
                TestServer.EACH_CALLER,
                call -> {
                    assertEquals(SLOW, call.body().readAllBytes().length);
                    TestServer.answer(call);
                });

        try (Socket socket = server.connect()) {
            OutputStream body = socket.getOutputStream();
            for (int request = 0; request < 2; request++) {
                body.write(head(SLOW).getBytes(UTF_8));
                for (int i = 0; i < 4; i++) {
                    Thread.sleep(700);
                    body.write(part);
                }
                String answer = firstPart(socket);
                assertTrue(answer.startsWith("HTTP/1.1 204 "), answer);
                assertFalse(answer.contains("connection: close"), answer);
            }
        }
    }

    @Test
    void noThreadIsHeldWhileTheConnectionWaits() throws Exception {
        startRefusing();
        try (Socket socket = server.connect()) {
            readTheAnswer(socket);

            Thread thread = threads.poll(10, TimeUnit.SECONDS);
            assertTrue(thread.join(Duration.ofMillis(1_500)), "it still runs");
        }
    }

    @Test
    void theTimerGoesWhenTheSandboxEndsTheConnection() throws Exception {
        startRefusing();
        try (Socket socket = server.connect()) {
            readTheAnswer(socket);
        }

        assertOneTimerWasEnded();
    }

    /** A stop ends the connection. Nothing waits for the time of the timer. */
    @Test
    void theTimerGoesWhenTheServiceStops() throws Exception {
        startRefusing();
        try (Socket socket = server.connect()) {
            readTheAnswer(socket);
            stopped = true;
            server.stop();

            assertOneTimerWasEnded();
        }
    }

    /** The body never comes, so the service has to wait for the caller. */
    private static void readTheAnswer(Socket socket) throws IOException {
        socket.getOutputStream().write(head().getBytes(UTF_8));
        String answer = firstPart(socket);
        assertTrue(answer.startsWith("HTTP/1.1 403 "), answer);
    }

    private static String firstPart(Socket socket) throws IOException {
        byte[] part = new byte[4096];
        int count = socket.getInputStream().read(part);
        assertTrue(count > 0, "no answer");
        return new String(part, 0, count, UTF_8);
    }

    /** A timer that ran to its end cannot be ended any more. */
    private void assertOneTimerWasEnded() throws InterruptedException {
        Boolean ended = timers.ended().poll(10, TimeUnit.SECONDS);
        assertEquals(true, ended, "null: nobody ended it, false: it was over");
    }

    private static String head() {
        return head(LARGE);
    }

    private static String head(long size) {
        return "PUT /job/v1/outputs/1 HTTP/1.1\r\nHost: localhost\r\nContent-Length: "
                + size
                + "\r\n\r\n";
    }

    /** Docs/spec/01, section 13. A slow machine can need more than the 2 seconds. */
    private static void assertEndsLater(LongBody.Seen seen) {
        assertTrue(seen.sent() < LARGE / 2, () -> "sent: " + seen.sent());
        assertTrue(seen.open().compareTo(Duration.ofMillis(1_500)) > 0, seen::toString);
        assertTrue(seen.open().compareTo(Duration.ofSeconds(10)) < 0, seen::toString);
    }

    private static void assertAnswered(String answer) {
        assertTrue(answer.startsWith("HTTP/1.1 204 "), answer);
        assertTrue(answer.contains("connection: close"), answer);
    }

    private static void assertRefused(String answer) {
        assertTrue(answer.startsWith("HTTP/1.1 403 "), answer);
        assertTrue(answer.contains("\"code\":\"role_missing\""), answer);
        assertTrue(answer.contains("connection: close"), answer);
    }
}
