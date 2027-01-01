package docvault.service.deletion;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.deletion.dao.TaskRow;
import docvault.service.log.LogLines;
import docvault.service.storage.MemoryStore;
import docvault.service.storage.ObjectName;
import docvault.service.storage.StoreFault;
import docvault.service.vault.VaultId;
import io.vertx.core.json.JsonObject;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.stream.LongStream;
import org.junit.jupiter.api.Test;

/** Which tasks a round visits, and what a fault does. DeletionStepsTest has the work itself. */
@Covers("NFR-55")
class DeletionRunTest {

    private static final int MORE_THAN_TWO_PARTS = 2 * DeletionRun.PART + 1;

    private final List<UUID> visited = new ArrayList<>();
    private List<DeletionTask> open = tasks(3);

    @Test
    void aRoundVisitsEachTaskOnce() {
        open = tasks(MORE_THAN_TWO_PARTS);

        run(this::visit, MORE_THAN_TWO_PARTS).round();

        assertEquals(open.stream().map(DeletionTask::id).toList(), visited);
    }

    /** The lock is asked again before each task. */
    @Test
    void onlyTheInstanceWithTheLockWorks() {
        AtomicInteger questions = new AtomicInteger();
        new DeletionRun(this::after, this::visit, () -> false).round();
        assertEquals(List.of(), visited);

        new DeletionRun(this::after, this::visit, () -> questions.incrementAndGet() < 3).round();
        assertEquals(1, visited.size());
    }

    @Test
    void aFaultOfOneTaskDoesNotStopTheOthers() {
        Consumer<DeletionTask> steps =
                task -> {
                    visit(task);
                    throw new IllegalStateException("CANARY-message");
                };

        List<JsonObject> lines = LogLines.of(() -> run(steps, 3).round());

        assertEquals(3, visited.size());
        assertEquals(1, lines.size());
        assertEquals("deletion_run_failed", lines.getFirst().getString("event"));
        assertEquals(3, lines.getFirst().getInteger("count"));
        assertFalse(lines.getFirst().containsKey("failureCode"));
        assertFalse(lines.toString().contains("CANARY-"), lines::toString);
    }

    /** Each other call would wait for the same time limit. But the keys and rows go. */
    @Test
    void onlyTheFirstTaskAsksS3WhenItIsAway() {
        MemoryStore store = new MemoryStore();
        List<UUID> onlyRows = new ArrayList<>();
        DeletionRun.Steps steps =
                new DeletionRun.Steps() {
                    @Override
                    public void run(DeletionTask task) {
                        visit(task);
                        store.deleteAllVersions(new ObjectName(task.id()));
                    }

                    @Override
                    public void runRows(DeletionTask task) {
                        onlyRows.add(task.id());
                    }
                };
        DeletionRun run = new DeletionRun(this::after, steps, () -> true);

        store.fault = Optional.of(StoreFault.UNREACHABLE);
        assertEquals("unreachable", codeOf(run));
        assertEquals(1, visited.size());
        assertEquals(open.stream().skip(1).map(DeletionTask::id).toList(), onlyRows);

        for (StoreFault fault : List.of(StoreFault.OTHER, StoreFault.WRONG_BUCKET)) {
            visited.clear();
            onlyRows.clear();
            store.fault = Optional.of(fault);
            assertEquals(fault.toString(), codeOf(run));
            assertEquals(3, visited.size());
            assertEquals(List.of(), onlyRows);
        }
    }

    private static String codeOf(DeletionRun run) {
        List<JsonObject> lines = LogLines.of(run::round);
        assertEquals(1, lines.size());
        return lines.getFirst().getString("failureCode");
    }

    @Test
    void aFaultOfTheDatabaseIsInTheLogToo() {
        DeletionRun run =
                new DeletionRun(
                        after -> {
                            throw new IllegalStateException("CANARY-message");
                        },
                        this::visit,
                        () -> true);

        List<JsonObject> lines = LogLines.of(run::round);

        assertEquals("deletion_run_failed", lines.getFirst().getString("event"));
        assertFalse(lines.toString().contains("CANARY-"), lines::toString);
    }

    @Test
    void theFirstRoundStartsAtOnce() throws InterruptedException {
        CountDownLatch worked = new CountDownLatch(3);
        try (DeletionRun run = run(task -> worked.countDown(), 3)) {
            run.start();
            assertTrue(worked.await(30, TimeUnit.SECONDS));
        }
    }

    /** The pause is longer than the test waits. */
    @Test
    void aNewTaskEndsThePause() throws InterruptedException {
        AtomicInteger visits = new AtomicInteger();
        try (DeletionRun run = run(task -> visits.incrementAndGet(), 3)) {
            run.start();
            waitFor(3, visits);
            run.wake(new RowsGone());
            waitFor(6, visits);
        }
    }

    private static void waitFor(int expected, AtomicInteger visits) throws InterruptedException {
        Instant end = Instant.now().plus(DeletionRun.PAUSE.dividedBy(2));
        while (visits.get() < expected && Instant.now().isBefore(end)) {
            Thread.sleep(20);
        }
        assertEquals(expected, visits.get());
    }

    @Test
    void afterTheEndNoTaskStarts() {
        DeletionRun run = run(this::visit, 3);
        run.close();

        run.round();

        assertEquals(List.of(), visited);
    }

    private DeletionRun run(Consumer<DeletionTask> steps, int expected) {
        assertEquals(expected, open.size());
        return new DeletionRun(this::after, steps::accept, () -> true);
    }

    private void visit(DeletionTask task) {
        visited.add(task.id());
    }

    /** As the worker finds them. */
    private List<DeletionTask> after(UUID last) {
        return open.stream()
                .filter(task ->
                        task.id().getLeastSignificantBits() > last.getLeastSignificantBits())
                .limit(DeletionRun.PART)
                .toList();
    }

    private static List<DeletionTask> tasks(int count) {
        return LongStream.rangeClosed(1, count)
                .mapToObj(number ->
                        new DeletionTask(
                                new TaskRow(
                                        new UUID(0, number),
                                        "TEST-user",
                                        Optional.of(new VaultId(new UUID(0, 1))),
                                        DeletionTarget.UPLOAD,
                                        new UUID(0, number),
                                        DeletionStep.NEW)))
                .toList();
    }
}
