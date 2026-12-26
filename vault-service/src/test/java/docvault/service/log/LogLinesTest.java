package docvault.service.log;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.vertx.core.json.JsonObject;
import java.io.PrintStream;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

/** The service can write the last line of a request after its client has the answer. */
class LogLinesTest {

    private static final Duration SHORT = Duration.ofMillis(50);

    private final UUID first = UUID.randomUUID();
    private final UUID second = UUID.randomUUID();
    private CompletableFuture<Void> last = CompletableFuture.completedFuture(null);

    @Test
    void theLateLineOfEachRequestIsThere() {
        List<JsonObject> lines =
                LogLines.ofRequests(() -> {
                    LogLines.answered(first.toString());
                    LogLines.answered(second.toString());
                    later(() -> end(second));
                    later(() -> end(first));
                });

        assertEquals(
                List.of(second.toString(), first.toString()),
                lines.stream().map(line -> line.getString("requestId")).toList());
    }

    /** The line of an older request, and another line of the same request, are not its end. */
    @Test
    void aRequestWithoutItsLastLineIsFound() {
        PrintStream before = System.out;

        AssertionError fault =
                assertThrows(
                        AssertionError.class,
                        () ->
                                LogLines.ofRequests(
                                        () -> {
                                            LogLines.answered(first.toString());
                                            end(second);
                                            SafeLog.info(LogEvent.REQUEST_FAILED, id(first));
                                        },
                                        SHORT));

        assertEquals(
                "1 of 1 requests have no line request_ended after PT0.05S", fault.getMessage());
        assertSame(before, System.out);
    }

    @Test
    void anActionWithoutARequestIsFound() {
        LogLines.answered(first.toString());

        assertThrows(AssertionError.class, () -> LogLines.ofRequests(() -> end(first), SHORT));
    }

    @Test
    void aRequestInTheOtherMethodIsFound() {
        assertThrows(
                AssertionError.class, () -> LogLines.of(() -> LogLines.answered(first.toString())));
        assertEquals(1, LogLines.of(() -> end(first)).size());
    }

    /** One after the other, each some time after the action. */
    private void later(Runnable work) {
        last =
                last.thenRunAsync(
                        work, CompletableFuture.delayedExecutor(100, TimeUnit.MILLISECONDS));
    }

    private static void end(UUID request) {
        SafeLog.info(LogEvent.REQUEST_ENDED, id(request));
    }

    private static IdField id(UUID request) {
        return new IdField(IdField.Name.REQUEST_ID, request);
    }
}
