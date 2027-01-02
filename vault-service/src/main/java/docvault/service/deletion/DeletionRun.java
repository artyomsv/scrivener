package docvault.service.deletion;

import docvault.service.db.Sql;
import docvault.service.deletion.dao.DeletionPickDao;
import docvault.service.log.CodeField;
import docvault.service.log.Field;
import docvault.service.log.LogEvent;
import docvault.service.log.NumberField;
import docvault.service.log.SafeLog;
import docvault.service.ops.InstanceGuard;
import docvault.service.storage.ObjectStoreException;
import docvault.service.storage.StoreFault;
import io.quarkus.runtime.LaunchMode;
import io.quarkus.runtime.StartupEvent;
import jakarta.annotation.PreDestroy;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.stream.Stream;

/**
 * Does the next steps of all deletion tasks whose time has come (docs/spec/README.md, section
 * 10.4). It works only in the instance with the lock.
 */
@Singleton
public class DeletionRun implements AutoCloseable {

    static final Duration PAUSE = Duration.ofSeconds(60);

    /** The most tasks of one question. */
    static final int PART = 100;

    /** Before each random ID. */
    private static final UUID FIRST = new UUID(0, 0);

    /** The work on one task. */
    @FunctionalInterface
    interface Steps {

        void run(DeletionTask task);

        /** Only the part that needs no S3: after it nobody can open the content. */
        default void runRows(DeletionTask task) {}
    }

    /** The tasks of one round that did not get on. */
    private static final class Faults {
        private long count;
        private RuntimeException first;

        /** Each other call to S3 would wait for the same time limit. Other faults come at once. */
        private boolean isStorageAway;

        void add(RuntimeException fault) {
            count++;
            if (first == null) {
                first = fault;
            }
        }
    }

    private final Function<UUID, List<DeletionTask>> dueAfter;
    private final Steps steps;
    private final BooleanSupplier mayWork;
    private final Thread thread;

    /** A wake-up during a round stays, so the next round starts at once. */
    final Semaphore wakeUps = new Semaphore(0);

    private volatile boolean closed;

    /** In a restored database the tasks of the delete list come first, and until then none runs. */
    @Inject
    DeletionRun(
            Sql sql,
            DeletionPickDao tasks,
            StepsOfTarget steps,
            InstanceGuard instance,
            AfterRestore restore) {
        this(sql, tasks, steps, () -> instance.isHeld() && restore.settle());
    }

    /**
     * @param mayWork true while this instance holds the lock, and nobody must look first
     */
    DeletionRun(Sql sql, DeletionPickDao tasks, Steps steps, BooleanSupplier mayWork) {
        this(
                after ->
                        sql.asWorker(tx -> tasks.due(tx, after, PART)).stream()
                                .map(DeletionTask::new)
                                .toList(),
                steps,
                mayWork);
    }

    /**
     * @param dueAfter the next tasks after this ID, not more than {@link #PART}
     */
    DeletionRun(Function<UUID, List<DeletionTask>> dueAfter, Steps steps, BooleanSupplier mayWork) {
        this.dueAfter = dueAfter;
        this.steps = steps;
        this.mayWork = mayWork;
        this.thread = Thread.ofPlatform().daemon().name("deletion-run").unstarted(this::repeat);
    }

    /** A second thread would disturb the tests of Quarkus (docs/spec/10, section 2). */
    void start(@Observes StartupEvent event) {
        if (LaunchMode.current() != LaunchMode.TEST) {
            start();
        }
    }

    /** New tasks are there. When this gets lost, the round after the pause finds them. */
    void wake(@Observes RowsGone event) {
        wakeUps.release();
    }

    /** The first round starts at once, so it goes on after a stop. */
    void start() {
        thread.start();
    }

    private void repeat() {
        while (!closed) {
            round();
            try {
                if (wakeUps.tryAcquire(PAUSE.toMillis(), TimeUnit.MILLISECONDS)) {
                    // One round does the work of all of them.
                    wakeUps.drainPermits();
                }
            } catch (InterruptedException e) {
                return;
            }
        }
    }

    /** Visits each task once. A task with a fault waits for the next round. */
    void round() {
        Faults faults = new Faults();
        try {
            UUID last = FIRST;
            while (last != null && canWork()) {
                last = part(dueAfter.apply(last), faults);
            }
        } catch (RuntimeException e) {
            faults.add(e);
        }
        if (faults.count > 0 && !closed) {
            SafeLog.error(LogEvent.DELETION_RUN_FAILED, faults.first, fields(faults));
        }
    }

    /** Gives the last ID of a full part, or null at the end of the round. */
    private UUID part(List<DeletionTask> tasks, Faults faults) {
        for (DeletionTask task : tasks) {
            if (!canWork()) {
                return null;
            }
            try {
                if (faults.isStorageAway) {
                    steps.runRows(task);
                } else {
                    steps.run(task);
                }
            } catch (ObjectStoreException e) {
                faults.add(e);
                faults.isStorageAway =
                        isAway(e) || Stream.of(e.getSuppressed()).anyMatch(DeletionRun::isAway);
            } catch (RuntimeException e) {
                faults.add(e);
            }
        }
        return tasks.size() == PART ? tasks.getLast().id() : null;
    }

    private static boolean isAway(Throwable failure) {
        return failure instanceof ObjectStoreException e && e.fault() == StoreFault.UNREACHABLE;
    }

    private boolean canWork() {
        return !closed && mayWork.getAsBoolean();
    }

    private static Field[] fields(Faults faults) {
        NumberField count = new NumberField(NumberField.Name.COUNT, faults.count);
        return switch (faults.first) {
            case ObjectStoreException e -> new Field[] {count, code(e.fault())};
            case LoginDeletionException e -> new Field[] {count, code(e.fault())};
            default -> new Field[] {count};
        };
    }

    private static CodeField code(Enum<?> fault) {
        return new CodeField(CodeField.Name.FAILURE_CODE, fault);
    }

    /** It can cut a step in the middle. The next start does this step again. */
    @Override
    @PreDestroy
    public void close() {
        closed = true;
        thread.interrupt();
    }
}
