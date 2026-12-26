package docvault.service.ops;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.service.log.LogLines;
import docvault.service.storage.StoreFault;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;
import org.eclipse.microprofile.health.HealthCheckResponse.Status;
import org.junit.jupiter.api.Test;

/** What the ready path and the log say about S3. DeletionAtStartTest has the whole service. */
@Covers("NFR-61")
class StorageWatchTest {

    private Supplier<Optional<StoreFault>> question = Optional::empty;
    private final StorageWatch watch = new StorageWatch(() -> question.get());

    @Test
    void beforeTheFirstAnswerTheServiceIsNotReady() {
        assertEquals(Status.DOWN, ready());
    }

    @Test
    void aGoodStorageIsReadyAtOnceAndWritesNoLine() {
        assertEquals(List.of(), linesAfter(Optional.empty(), Optional.empty()));
        assertEquals(Status.UP, ready());
    }

    @Test
    void eachChangeHasOneLine() {
        Optional<StoreFault> away = Optional.of(StoreFault.UNREACHABLE);
        Optional<StoreFault> refused = Optional.of(StoreFault.ACCESS_DENIED);

        assertEquals(List.of("storage_away unreachable"), linesAfter(away, away));
        assertEquals(Status.DOWN, ready());

        assertEquals(List.of("storage_away access_denied"), linesAfter(refused, refused));
        assertEquals(Status.DOWN, ready());

        assertEquals(List.of("storage_back null"), linesAfter(Optional.empty(), Optional.empty()));
        assertEquals(Status.UP, ready());

        assertEquals(List.of("storage_away access_denied"), linesAfter(refused));
        assertEquals(Status.DOWN, ready());
    }

    /** Without its row the service does not know its buckets. The thread goes on. */
    @Test
    void aFaultOfTheDatabaseIsNoGoodAnswer() {
        question =
                () -> {
                    throw new IllegalStateException("CANARY-message");
                };

        assertEquals(List.of("storage_away other"), lines(watch::ask));
        assertEquals(Status.DOWN, ready());
        assertEquals(List.of("storage_back null"), linesAfter(Optional.empty()));
    }

    /** The end of the service comes in the middle of a question and closes the client. */
    @Test
    void theEndOfTheServiceIsNoFaultOfS3() {
        linesAfter(Optional.empty());
        question =
                () -> {
                    watch.close();
                    return Optional.of(StoreFault.UNREACHABLE);
                };

        assertEquals(List.of(), lines(watch::ask));
    }

    /** The cluster takes the service away after three red answers, which is after 20 seconds. */
    @Test
    void aLostAnswerIsAskedAgainSoon() {
        linesAfter(Optional.empty());
        assertEquals(StorageWatch.PAUSE, watch.pause());

        linesAfter(Optional.of(StoreFault.UNREACHABLE));
        assertEquals(StorageWatch.PAUSE_AFTER_A_FAULT, watch.pause());
    }

    private Status ready() {
        return new StorageReady(watch).call().getStatus();
    }

    /** Asks once for each fault and gives event and code of each line. */
    @SafeVarargs
    private List<String> linesAfter(Optional<StoreFault>... faults) {
        return lines(() -> {
            for (Optional<StoreFault> fault : faults) {
                question = () -> fault;
                watch.ask();
            }
        });
    }

    private static List<String> lines(Runnable work) {
        return LogLines.of(work).stream()
                .map(line -> line.getString("event") + " " + line.getString("failureCode"))
                .toList();
    }
}
