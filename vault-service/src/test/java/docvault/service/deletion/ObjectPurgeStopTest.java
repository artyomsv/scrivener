package docvault.service.deletion;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.document.TestUploads.Rows;
import docvault.service.log.LogLines;
import docvault.service.storage.StoreFault;
import io.vertx.core.json.JsonObject;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.BrokenBarrierException;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** A stop in the middle, two instances at the same time, and what the log says about it. */
@Covers({"NFR-55", "NFR-61"})
class ObjectPurgeStopTest {

    /** No code of the service catches it, so what is left is the same as after the end. */
    private static final class Stopped extends Error {
        private static final long serialVersionUID = 1;
    }

    /** All that a line can have (docs/spec/09, section 16.1). None of them is an ID or a name. */
    private static final Set<String> FIELDS =
            Set.of(
                    "ts",
                    "level",
                    "service",
                    "version",
                    "event",
                    "count",
                    "failureCode",
                    "errorClass",
                    "errorAt");

    private final TestPurge test = new TestPurge();

    @AfterEach
    void close() {
        test.close();
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void theNextStartFinishesTheWork(boolean isFileLeft) {
        String user = test.users.add();
        Rows write = test.unfinished(user, 61);
        if (isFileLeft) {
            test.store.beforeDelete = name -> stop();
        } else {
            test.store.afterDelete = name -> stop();
        }

        assertThrows(Stopped.class, () -> test.purge().round());
        assertEquals(List.of("DELETE_PENDING"), test.state(user, write));
        assertEquals(isFileLeft, test.isInStorage(write));

        test.store.beforeDelete = name -> {};
        test.store.afterDelete = name -> {};
        assertEquals(ObjectPurge.DAY, test.purge().round());
        assertEquals(List.of(), test.state(user, write));
        assertFalse(test.isInStorage(write));
    }

    /** The lock of the instance can move while the old one still works. */
    @Test
    void twoInstancesDeleteEachRowOnce() {
        String user = test.users.add();
        List<Rows> files = List.of(test.marked(user, 0), test.unfinished(user, 61));
        CyclicBarrier both = new CyclicBarrier(2);
        test.store.beforeDelete = name -> meet(both);

        List<JsonObject> lines = LogLines.of(this::roundOfTwo);

        files.forEach(file -> assertEquals(List.of(), test.state(user, file)));
        assertTrue(test.store.files.isEmpty());
        assertEquals(
                2,
                lines.stream()
                        .filter(line -> line.getString("event").equals("object_purge_ended"))
                        .mapToInt(line -> line.getInteger("count"))
                        .sum(),
                lines::toString);
        assertFalse(lines.toString().contains("object_purge_failed"), lines::toString);
    }

    private void roundOfTwo() {
        try (ExecutorService threads = Executors.newFixedThreadPool(2)) {
            Future<?> one = threads.submit(() -> test.purge().round());
            Future<?> two = threads.submit(() -> test.purge().round());
            one.get(1, TimeUnit.MINUTES);
            two.get(1, TimeUnit.MINUTES);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        } catch (ExecutionException | TimeoutException e) {
            throw new IllegalStateException(e);
        }
    }

    /** The lock is asked again before each file. */
    @Test
    void onlyTheInstanceWithTheLockWorks() {
        String user = test.users.add();
        test.marked(user, 0);
        test.marked(user, 0);
        AtomicInteger questions = new AtomicInteger();

        ObjectPurge without = test.purge(test.store, test.list, () -> false);
        assertEquals(ObjectPurge.PAUSE_WITHOUT_THE_LOCK, without.round());
        assertEquals(2, test.store.files.size());

        ObjectPurge losing =
                test.purge(test.store, test.list, () -> questions.incrementAndGet() < 3);
        assertEquals(ObjectPurge.PAUSE_WITHOUT_THE_LOCK, losing.round());
        assertEquals(1, test.store.files.size());

        ObjectPurge ended = test.purge();
        ended.close();
        ended.round();
        assertEquals(1, test.store.files.size());
    }

    @Test
    void theLogHoldsOnlyCountsAndCodes() {
        String user = test.users.add();
        test.marked(user, 0);
        test.unfinished(user, 61);
        test.store.fault = Optional.of(StoreFault.UNREACHABLE);

        List<JsonObject> failed = LogLines.of(() -> test.purge().round());
        test.store.fault = Optional.empty();
        List<JsonObject> ended = LogLines.of(() -> test.purge().round());
        List<JsonObject> nothing = LogLines.of(() -> test.purge().round());

        assertEquals(1, failed.size());
        assertEquals("object_purge_failed", failed.getFirst().getString("event"));
        assertEquals(1, failed.getFirst().getInteger("count"));
        assertEquals("unreachable", failed.getFirst().getString("failureCode"));
        assertEquals(1, ended.size());
        assertEquals("object_purge_ended", ended.getFirst().getString("event"));
        assertEquals(2, ended.getFirst().getInteger("count"));
        assertEquals(List.of(), nothing);
        for (JsonObject line : List.of(failed.getFirst(), ended.getFirst())) {
            assertTrue(FIELDS.containsAll(line.fieldNames()), line::toString);
        }
    }

    private static void stop() {
        throw new Stopped();
    }

    private static void meet(CyclicBarrier both) {
        try {
            both.await(30, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        } catch (BrokenBarrierException | TimeoutException e) {
            throw new IllegalStateException("The other instance did not come", e);
        }
    }
}
