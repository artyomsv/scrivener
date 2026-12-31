package docvault.service.web;

import static java.nio.charset.StandardCharsets.UTF_8;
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
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * What the service does with a large body after it has refused it. RefusedBodyTest of stack-tests
 * looks at the way through "web".
 */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"NFR-17", "NFR-24"})
class RefusedBodyTest {

    private static final String PATH = "/api/test/bodies";
    private static final String MARK = "X-Docvault-Request: 1";
    private static final String OWN = "Origin: " + TestApi.ORIGIN;
    private static final String FOREIGN = "Origin: https://canary.localhost";

    private static final long LARGE = 50_000_000;

    /** Fits into one part, so the service still sees what comes behind it. */
    private static final int SMALL = 2_000;

    /** The bodies of the memory test are 1 GB together. */
    private static final int CALLERS = 200;

    private static final long MIDDLE = 5_000_000;
    private static final long MOST_MEMORY = 128L * 1024 * 1024;

    @Inject TestPaths paths;

    private TestApi api;

    @BeforeEach
    void connect() {
        api = new TestApi();
    }

    /** The caller never stops by itself: it gets the answer, a pause, and then the end. */
    @ParameterizedTest
    @CsvSource({"403, origin_refused", "413, file_too_large"})
    void theCallerCanReadTheAnswerAndSendsOnlyAPart(int status, String code) throws Exception {
        LongBody.Seen seen = LongBody.send(api.open(), head(status, LARGE), LARGE);

        assertAnswer(status, code, seen);
        assertTrue(seen.sent() < LARGE / 2, () -> "sent: " + seen.sent());
        assertOpenForTwoSeconds(seen.open());
    }

    /**
     * The answer says "Connection: close", so the next request on this connection is not run, also
     * when it is a good one. It comes together with the refused one, or after the answer.
     */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void aRequestBehindARefusedBodyIsNotRun(boolean together) throws Exception {
        int before = paths.changes();
        String rest =
                "0".repeat(SMALL) + TestApi.head(TestPaths.CHANGES, "Content-Length: 0", MARK, OWN);
        try (Socket socket = api.open()) {
            String answer;
            if (together) {
                TestApi.write(socket, head(403, SMALL) + rest);
                answer = "";
            } else {
                TestApi.write(socket, head(403, SMALL));
                answer = firstPart(socket);
                TestApi.write(socket, rest);
            }
            answer += TestApi.untilTheEnd(socket);

            assertTrue(answer.startsWith("HTTP/1.1 403 "), answer);
            assertEquals(1, answer.split("HTTP/1.1", -1).length - 1, answer);
        }
        assertEquals(before, paths.changes());
    }

    private static String firstPart(Socket socket) throws IOException {
        byte[] part = new byte[4096];
        int count = socket.getInputStream().read(part);
        assertTrue(count > 0, "no answer");
        return new String(part, 0, count, UTF_8);
    }

    @Test
    void manyRefusedBodiesNeedLittleMemory() throws Exception {
        CountDownLatch answers = new CountDownLatch(CALLERS);
        List<Future<Boolean>> calls = new ArrayList<>();
        try (ExecutorService callers = Executors.newVirtualThreadPerTaskExecutor()) {
            UsedMemory memory = new UsedMemory();
            for (int i = 0; i < CALLERS; i++) {
                calls.add(callers.submit(waitingCaller(answers)));
            }
            assertTrue(answers.await(60, TimeUnit.SECONDS), () -> "missing: " + answers);

            memory.look();

            assertTrue(memory.most() < MOST_MEMORY, () -> "bytes: " + memory.most());
            for (Future<Boolean> call : calls) {
                assertTrue(call.get());
            }
        }
    }

    private Callable<Boolean> waitingCaller(CountDownLatch answers) {
        return () -> {
            LongBody.Seen seen =
                    LongBody.send(api.open(), head(413, MIDDLE), MIDDLE, answers::countDown);
            return seen.answer().startsWith("HTTP/1.1 413 ");
        };
    }

    private static String head(int status, long size) {
        String length = "Content-Length: " + size;
        return status == 403
                ? TestApi.head(
                        PATH, "Content-Type: application/octet-stream", length, MARK, FOREIGN)
                : TestApi.head(PATH, "Content-Type: application/json", length, MARK, OWN);
    }

    private static void assertAnswer(int status, String code, LongBody.Seen seen) {
        assertTrue(seen.answer().startsWith("HTTP/1.1 " + status + " "), seen::answer);
        assertTrue(seen.answer().contains("\"code\":\"" + code + "\""), seen::answer);
        assertTrue(seen.answer().contains("connection: close"), seen::answer);
        assertEquals(1, seen.answer().split("HTTP/1.1", -1).length - 1, seen::answer);
    }

    /** Docs/spec/01, section 13. A slow machine can need more. */
    private static void assertOpenForTwoSeconds(Duration open) {
        assertTrue(open.compareTo(Duration.ofMillis(1_500)) > 0, () -> "open: " + open);
        assertTrue(open.compareTo(Duration.ofSeconds(10)) < 0, () -> "open: " + open);
    }
}
