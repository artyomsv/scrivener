package docvault.service.job;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;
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
import java.net.Socket;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** A sandbox that sends a large file which the service does not take. */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers("NFR-66")
class RefusedOutputTest {

    private static final long LARGE = 50_000_000;

    @Inject TestServer server;
    @Inject Vertx vertx;

    private CountedTimers timers;
    private boolean stopped;

    @BeforeEach
    void start() {
        timers = new CountedTimers(vertx);
        server.start(
                timers.vertx(),
                call -> {
                    throw new Refusal(ErrorCode.ROLE_MISSING);
                },
                TestServer::answer);
    }

    @AfterEach
    void stop() {
        if (!stopped) {
            server.stop();
        }
    }

    @Test
    void theSandboxCanReadTheAnswerAndSendsOnlyAPart() throws Exception {
        LongBody.Seen seen = LongBody.send(server.connect(), head(), LARGE);

        System.out.println("TRIAL internal sent " + seen.sent() + " open " + seen.open());
        assertRefused(seen.answer());
        assertTrue(seen.sent() < LARGE / 2, () -> "sent: " + seen.sent());
        assertTrue(seen.open().compareTo(Duration.ofMillis(1_500)) > 0, seen::toString);
        assertTrue(seen.open().compareTo(Duration.ofSeconds(10)) < 0, seen::toString);
    }

    @Test
    void theTimerGoesWhenTheSandboxEndsTheConnection() throws Exception {
        try (Socket socket = server.connect()) {
            readTheAnswer(socket);
        }

        assertOneTimerWasEnded();
    }

    /** A stop ends the connection. Nothing waits for the time of the timer. */
    @Test
    void theTimerGoesWhenTheServiceStops() throws Exception {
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
        byte[] part = new byte[4096];
        int count = socket.getInputStream().read(part);
        assertTrue(count > 0, "no answer");
        assertTrue(new String(part, 0, count, UTF_8).startsWith("HTTP/1.1 403 "));
    }

    /** A timer that ran to its end cannot be ended any more. */
    private void assertOneTimerWasEnded() throws InterruptedException {
        Boolean ended = timers.ended().poll(10, TimeUnit.SECONDS);
        assertEquals(Boolean.TRUE, ended, "null: nobody ended it, false: it was over");
    }

    private static String head() {
        return "PUT /job/v1/outputs/1 HTTP/1.1\r\nHost: localhost\r\nContent-Length: "
                + LARGE
                + "\r\n\r\n";
    }

    private static void assertRefused(String answer) {
        assertTrue(answer.startsWith("HTTP/1.1 403 "), answer);
        assertTrue(answer.contains("\"code\":\"role_missing\""), answer);
        assertTrue(answer.contains("connection: close"), answer);
    }
}
