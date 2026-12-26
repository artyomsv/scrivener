package docvault.gateway;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import java.io.IOException;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

// Copied from artyomsv/code-spire, commit 992eb3a85c14779ce81e61636064776f7db4d022, and changed:
// spire-model-proxy/src/test/java/dev/codespire/modelproxy/ModelProxyAdmissionTest.java,
// licence FSL-1.1-ALv2.
/**
 * T-GTW-07: the limits of part 04, section 19.7. Here a request has 1 second, and the JDK server
 * closes a file after 5 seconds (build.gradle.kts).
 */
@Covers("NFR-22")
class LimitsTest {

    private static final int REQUESTS = 4;
    private static final int CONNECTIONS = 16;
    private static final Limits LIMITS =
            new Limits(REQUESTS, Duration.ofSeconds(1), Duration.ofMinutes(1));

    /** Longer than the 1 second of a request, and shorter than the 5 seconds of a file. */
    private static final int SOON = 3_500;

    private final Semaphore arrived = new Semaphore(0);
    private final CountDownLatch open = new CountDownLatch(1);
    private TestGateway gateway;

    @BeforeEach
    void start() throws Exception {
        gateway =
                new TestGateway(
                        (route, exchange, body) -> {
                            body.readAllBytes();
                            if (route == Route.JOB_RESULT) {
                                arrived.release();
                                waitUntilOpen();
                            }
                            exchange.sendResponseHeaders(204, -1);
                        },
                        LIMITS);
    }

    @AfterEach
    void stop() {
        open.countDown();
        gateway.close();
    }

    @Test
    void theNumbersAreThoseOfTheSpecification() {
        assertEquals(
                new Limits(4, Duration.ofSeconds(60), Duration.ofMinutes(10)), Limits.PRODUCTION);
        assertEquals(
                Map.of(
                        "sun.net.httpserver.maxReqTime", "300",
                        "sun.net.httpserver.maxRspTime", "360",
                        "jdk.httpserver.maxConnections", "16",
                        "sun.net.httpserver.maxReqHeaderSize", "16384",
                        "sun.net.httpserver.nodelay", "true"),
                ServerLimits.PRODUCTION);
    }

    @Test
    void oneRequestTooManyIsRefusedAndTheNextOneWorks() throws Exception {
        List<RawCall> waiting = new ArrayList<>();
        try {
            for (int i = 0; i < REQUESTS; i++) {
                waiting.add(gateway.open().write(result()));
            }
            assertTrue(arrived.tryAcquire(REQUESTS, 10, TimeUnit.SECONDS), "they did not arrive");

            String refused = gateway.send("POST /job/v1/key", "Content-Length: 0");
            assertTrue(refused.startsWith("HTTP/1.1 503 "), refused);
            assertTrue(refused.contains("\r\nRetry-after: 1\r\n"), refused);
            assertTrue(refused.contains("\"code\":\"service_unavailable\""), refused);

            open.countDown();
            for (RawCall call : waiting) {
                assertNoContent(call.answer());
            }
        } finally {
            for (RawCall call : waiting) {
                call.close();
            }
        }
        assertNoContent(gateway.send("POST /job/v1/key", "Content-Length: 0"));
    }

    @Test
    void oneConnectionTooManyIsClosed() throws Exception {
        List<Socket> sockets = new ArrayList<>();
        try {
            for (int i = 0; i < CONNECTIONS; i++) {
                sockets.add(connect());
            }
            try (Socket oneMore = connect()) {
                assertTrue(isClosed(oneMore, 5_000));
            }
            for (Socket socket : sockets) {
                assertFalse(isClosed(socket, 50));
            }
        } finally {
            for (Socket socket : sockets) {
                socket.close();
            }
        }
    }

    @Test
    void largeHeadersAreRefused() throws Exception {
        String large = "X-Test: " + "a".repeat(17 * 1024);
        String small = "X-Test: " + "a".repeat(15 * 1024);

        assertEquals("", gateway.send("POST /job/v1/key", "Content-Length: 0", large));
        assertNoContent(gateway.send("POST /job/v1/key", "Content-Length: 0", small));
    }

    @Test
    void headersThatNeverEndAreClosed() throws Exception {
        try (RawCall call = gateway.open().write(TestGateway.head("POST /job/v1/key"))) {
            assertTrue(call.closesWithin(SOON));
        }
    }

    @Test
    void aHandshakeThatNeverEndsIsClosed() throws Exception {
        try (Socket socket = connect()) {
            // The first byte of a TLS handshake
            socket.getOutputStream().write(0x16);

            assertTrue(isClosed(socket, SOON));
        }
    }

    @Test
    void aBodyThatNeverEndsIsClosed() throws Exception {
        try (RawCall call = gateway.open().write(unfinished("POST /job/v1/key"))) {
            assertTrue(call.closesWithin(SOON));
        }
        assertEquals("gw route=job_key status=0", withoutTime(gateway.lines(1).getFirst()));
    }

    @Test
    void aBodyOfARefusedRequestIsClosedToo() throws Exception {
        try (RawCall call = gateway.open().write(unfinished("POST /TEST-path"))) {
            String answer = call.answer();
            assertTrue(answer.startsWith("HTTP/1.1 404 "), answer);
        }
    }

    @Test
    void aFileHasMoreTimeButNotForever() throws Exception {
        try (RawCall call = gateway.open().write(unfinished("PUT /job/v1/outputs/1"))) {
            assertFalse(call.closesWithin(SOON));
            assertTrue(call.closesWithin(10_000));
        }
    }

    /** After the whole request is there, the target may work longer than the request had time. */
    @Test
    void theTimeDoesNotCutTheWorkOfTheTarget() throws Exception {
        try (TestGateway slow =
                new TestGateway(
                        (route, exchange, body) -> {
                            body.readAllBytes();
                            sleep(Duration.ofSeconds(2));
                            exchange.sendResponseHeaders(204, -1);
                        },
                        LIMITS)) {
            assertNoContent(slow.send("POST /job/v1/key", "Content-Length: 0"));
        }
    }

    /** Else a service that never answers holds a place until the end of the gateway. */
    @Test
    void aCallThatNeverEndsIsClosed() throws Exception {
        try (TestGateway stuck =
                new TestGateway(
                        (route, exchange, body) -> {
                            body.readAllBytes();
                            sleep(Duration.ofMinutes(1));
                            throw new IOException("the call was ended");
                        },
                        new Limits(REQUESTS, Duration.ofSeconds(1), Duration.ofSeconds(2)))) {
            assertEquals("", stuck.send("PUT /job/v1/outputs/1", "Content-Length: 0"));
            assertEquals("gw route=job_output status=0", withoutTime(stuck.lines(1).getFirst()));
        }
    }

    private static String result() {
        return TestGateway.head("POST /job/v1/result", "Content-Length: 0") + "\r\n";
    }

    /** The head announces 100 bytes, and only 5 come. */
    private static String unfinished(String requestLine) {
        return TestGateway.head(requestLine, "Content-Length: 100") + "\r\nTEST-";
    }

    private static String withoutTime(String line) {
        return line.replaceFirst(" ms=[0-9]+$", "");
    }

    private Socket connect() throws IOException {
        return new Socket(gateway.address().getAddress(), gateway.address().getPort());
    }

    private static boolean isClosed(Socket socket, int millis) throws IOException {
        socket.setSoTimeout(millis);
        try {
            return socket.getInputStream().read() == -1;
        } catch (SocketTimeoutException e) {
            return false;
        } catch (IOException e) {
            return true;
        }
    }

    private void waitUntilOpen() {
        try {
            open.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static void sleep(Duration time) {
        try {
            Thread.sleep(time);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static void assertNoContent(String answer) {
        assertTrue(answer.startsWith("HTTP/1.1 204 "), answer);
    }
}
