package docvault.service.job;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.service.db.PoolSettings;
import docvault.service.ops.TestCertificate;
import docvault.service.storage.TestText;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.Arrays;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** The body as a handler reads it. */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
class BodyStreamTest {

    /** The limit of part 04, slice 4. */
    private static final int MOST_MEMORY = 32 * 1024 * 1024;

    private static final int LARGEST = 200_000_000;
    private static final int KEY_LIMIT = 4096;

    /** InternalRouteTest looks at the 30 seconds of the service. */
    private static final Duration SILENCE = Duration.ofSeconds(1);

    @Inject TestServer server;

    @AfterEach
    void stop() {
        server.stop();
    }

    /** All bytes come in the right order, and the service holds only a few of them. */
    @Test
    void theLargestBodyNeedsLittleMemory() throws Exception {
        MessageDigest received = MessageDigest.getInstance("SHA-256");
        DigestInputStream sent =
                new DigestInputStream(new TestText(LARGEST), MessageDigest.getInstance("SHA-256"));
        CompletableFuture<Long> growth = new CompletableFuture<>();
        server.start(
                TestServer.EACH_CALLER,
                call -> {
                    growth.complete(copy(call.body(), received::update));
                    TestServer.answer(call);
                });

        assertEquals(
                204,
                server.send(server.output(BodyPublishers.ofInputStream(() -> sent))).statusCode());

        assertArrayEquals(sent.getMessageDigest().digest(), received.digest());
        assertTrue(growth.join() <= MOST_MEMORY, () -> "bytes: " + growth.join());
    }

    /** The planted fault for the test above: it must see a handler that holds the whole body. */
    @Test
    void theMeasurementFindsABodyThatIsHeld() throws Exception {
        int length = 2 * MOST_MEMORY;
        ByteArrayOutputStream held = new ByteArrayOutputStream();
        CompletableFuture<Long> growth = new CompletableFuture<>();
        server.start(
                TestServer.EACH_CALLER,
                call -> {
                    growth.complete(copy(call.body(), held::writeBytes));
                    TestServer.answer(call);
                });

        server.send(server.output(BodyPublishers.ofInputStream(() -> new TestText(length))));

        assertEquals(length, held.size());
        assertTrue(growth.join() > MOST_MEMORY, () -> "bytes: " + growth.join());
    }

    /** The handler does not read. Then the client can send no more than the network holds. */
    @Test
    void aSlowHandlerStopsTheSender() throws Exception {
        CountDownLatch mayRead = new CountDownLatch(1);
        AtomicLong sent = new AtomicLong();
        server.start(
                TestServer.EACH_CALLER,
                call -> {
                    await(mayRead);
                    call.body().transferTo(OutputStream.nullOutputStream());
                    TestServer.answer(call);
                });
        CompletableFuture<HttpResponse<String>> response =
                server.client()
                        .sendAsync(
                                server.output(BodyPublishers.ofInputStream(() -> counted(sent))),
                                HttpResponse.BodyHandlers.ofString());

        long before = -1;
        while (sent.get() == 0 || sent.get() != before) {
            assertFalse(response.isDone(), "The answer came before the body was read");
            before = sent.get();
            Thread.sleep(1000);
        }

        assertTrue(before < MOST_MEMORY, "sent: " + before);
        mayRead.countDown();
        assertEquals(204, response.get(120, TimeUnit.SECONDS).statusCode());
        assertEquals(LARGEST, sent.get());
    }

    /** The first head announces too much. The second body has no length and does not end. */
    @ParameterizedTest
    @CsvSource({"Content-Length: 4097, 0", "Transfer-Encoding: chunked, 4097"})
    void theFirstByteOverTheLimitIsRefused(String header, int bytes) throws Exception {
        startReader();
        String part = Integer.toHexString(bytes) + "\r\n" + "T".repeat(bytes) + "\r\n";

        String answer = server.answerTo(header, bytes == 0 ? "" : part);

        assertTrue(answer.startsWith("HTTP/1.1 413 "), answer);
        assertTrue(answer.contains("\"code\":\"file_too_large\""), answer);
    }

    @Test
    void theLastPermittedByteIsTaken() throws Exception {
        startReader();

        assertEquals(
                204,
                server.send(
                                server.request("/job/v1/key")
                                        .POST(
                                                BodyPublishers.ofInputStream(
                                                        () -> new TestText(KEY_LIMIT)))
                                        .build())
                        .statusCode());
    }

    @Test
    void aBrokenBodyEndsTheHandler() throws Exception {
        CompletableFuture<ErrorCode> fault = new CompletableFuture<>();
        server.start(
                TestServer.EACH_CALLER,
                call -> {
                    try {
                        call.body().transferTo(OutputStream.nullOutputStream());
                    } catch (Refusal e) {
                        fault.complete(e.code());
                        throw e;
                    }
                });

        try (Socket socket = server.connect()) {
            TestServer.send(socket, "Content-Length: 100", "TEST-");
        }

        assertEquals(ErrorCode.MALFORMED_REQUEST, fault.get(20, TimeUnit.SECONDS));
    }

    /** The sender keeps the connection open, but 95 bytes never come. */
    @Test
    void aSilentSenderIsCutOff() throws Exception {
        server.start(SILENCE, BodyStreamTest::readAll);
        long start = System.nanoTime();

        String answer = server.answerTo("Content-Length: 100", "TEST-");

        // Without its own limit, the stream would end with the connection after 60 seconds.
        Duration waited = Duration.ofNanos(System.nanoTime() - start);
        assertTrue(waited.compareTo(SILENCE) >= 0, waited::toString);
        assertTrue(waited.compareTo(BodyStream.MAX_SILENCE) < 0, waited::toString);

        assertTrue(answer.startsWith("HTTP/1.1 400 "), answer);
        assertTrue(answer.contains("\"code\":\"malformed_request\""), answer);
    }

    private void startReader() {
        server.start(TestServer.EACH_CALLER, BodyStreamTest::readAll);
    }

    private static void readAll(InternalCall call) throws IOException {
        call.body().transferTo(OutputStream.nullOutputStream());
        TestServer.answer(call);
    }

    /** Gives the largest growth of the memory. It looks about ten times. */
    private static long copy(InputStream body, Consumer<byte[]> target) throws IOException {
        UsedMemory memory = new UsedMemory();
        byte[] part = new byte[64 * 1024];
        long total = 0;
        long nextLook = 0;
        for (int got = body.read(part); got >= 0; got = body.read(part)) {
            target.accept(Arrays.copyOf(part, got));
            total += got;
            if (total >= nextLook) {
                memory.look();
                nextLook += LARGEST / 10;
            }
        }
        memory.look();
        return memory.most();
    }

    private static InputStream counted(AtomicLong sent) {
        return new InputStream() {
            private final InputStream text = new TestText(LARGEST);

            @Override
            public int read() {
                throw new UnsupportedOperationException("The client reads parts");
            }

            @Override
            public int read(byte[] target, int offset, int count) throws IOException {
                int got = text.read(target, offset, count);
                sent.addAndGet(Math.max(0, got));
                return got;
            }
        };
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(120, TimeUnit.SECONDS)) {
                throw new IllegalStateException("The test did not let the handler read");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
