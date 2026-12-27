package docvault.service.deletion;

import docvault.service.db.Sql;
import docvault.service.document.UploadLimits;
import docvault.service.log.CodeField;
import docvault.service.log.Field;
import docvault.service.log.LogEvent;
import docvault.service.log.NumberField;
import docvault.service.log.SafeLog;
import docvault.service.ops.Features;
import docvault.service.ops.InstanceGuard;
import docvault.service.storage.DeleteList;
import docvault.service.storage.DeleteListFile;
import docvault.service.storage.DueFile;
import docvault.service.storage.ObjectStore;
import docvault.service.storage.ObjectStoreException;
import docvault.service.storage.OldFiles;
import docvault.service.storage.Storage;
import docvault.service.storage.UnknownFiles;
import io.quarkus.runtime.LaunchMode;
import io.quarkus.runtime.StartupEvent;
import jakarta.annotation.PreDestroy;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Deletes for ever what is over (docs/spec/02, sections 12.3 and 14.4): marked files of all vaults,
 * writes that never ended, and old files of the delete list. It works at the start and then once a
 * day, only with the worker role and only in the instance with the lock.
 *
 * <p>The database says which stored file goes, and never a list of S3. Its row goes after S3
 * confirmed the deletion. So after a fault or a stop the next round finds the row and does the
 * rest. At the end it lets {@link UnknownFiles} count the files that no row names, and delete the
 * old ones when a flag permits it.
 */
@Singleton
public class ObjectPurge implements AutoCloseable {

    /** The most files of one question. */
    static final int PART = 500;

    static final Duration DAY = Duration.ofDays(1);
    static final Duration PAUSE_AFTER_A_FAULT = Duration.ofHours(1);
    static final Duration PAUSE_WITHOUT_THE_LOCK = Duration.ofMinutes(1);

    /** L72. A restore of the oldest backup needs each entry since then. */
    static final Duration BACKUPS_KEPT = Duration.ofDays(35);

    /**
     * @param unfinished a write that is older than this has no process any more
     * @param deleteList how long a file of the delete list stays
     */
    record Ages(Duration unfinished, Duration deleteList) {}

    /** What one round did. */
    private static final class Result {
        private long gone;
        private long faults;
        private RuntimeException first;

        void add(RuntimeException fault) {
            faults++;
            if (first == null) {
                first = fault;
            }
        }
    }

    private final Sql sql;
    private final OldFiles files;
    private final Supplier<ObjectStore> store;
    private final Supplier<DeleteList> list;
    private final Ages ages;
    private final Predicate<BooleanSupplier> count;
    private final BooleanSupplier mayWork;
    private final Thread thread;

    private volatile boolean closed;

    /** The start checks open the storage later, so each round asks for it. */
    @Inject
    ObjectPurge(
            Sql sql,
            OldFiles files,
            Storage storage,
            UploadLimits uploads,
            RetentionLimits retention,
            UnknownFiles unknown,
            Features features,
            InstanceGuard instance) {
        this(
                sql,
                files,
                storage::files,
                storage::deleteList,
                new Ages(uploads.unfinished(), retention.deleteList()),
                mayWork ->
                        features.isOn(Features.DELETE_OBJECT_GARBAGE)
                                ? unknown.countAndDelete(mayWork)
                                : unknown.count(mayWork),
                instance::isHeld);
    }

    /**
     * @param count comes last in each round, and false means that it has to come again soon
     * @param mayWork true while this instance holds the lock
     */
    ObjectPurge(
            Sql sql,
            OldFiles files,
            Supplier<ObjectStore> store,
            Supplier<DeleteList> list,
            Ages ages,
            Predicate<BooleanSupplier> count,
            BooleanSupplier mayWork) {
        this.sql = sql;
        this.files = files;
        this.store = store;
        this.list = list;
        this.ages = ages;
        this.count = count;
        this.mayWork = mayWork;
        this.thread = Thread.ofPlatform().daemon().name("object-purge").unstarted(this::repeat);
    }

    /** Scheduled work is off in the tests of Quarkus (docs/spec/10, section 2). */
    void start(@Observes StartupEvent event) {
        if (LaunchMode.current() != LaunchMode.TEST) {
            thread.start();
        }
    }

    private void repeat() {
        while (!closed) {
            try {
                Thread.sleep(round());
            } catch (InterruptedException e) {
                return;
            }
        }
    }

    /** Works once, and gives the time until the next round. */
    Duration round() {
        Result result = new Result();
        withFaults(result, () -> purgeFiles(result));
        withFaults(result, () -> purgeList(result));
        write(result);
        boolean isCounted = canWork() && count.test(this::canWork);
        if (!canWork()) {
            return PAUSE_WITHOUT_THE_LOCK;
        }
        return result.faults == 0 && isCounted ? DAY : PAUSE_AFTER_A_FAULT;
    }

    /** The two buckets have own rights, so a fault of one does not stop the work in the other. */
    private void withFaults(Result result, Runnable work) {
        if (!canWork()) {
            return;
        }
        try {
            work.run();
        } catch (RuntimeException e) {
            result.add(e);
        }
    }

    private void purgeFiles(Result result) {
        sql.asWorker(tx -> {
            files.giveUpOld(tx, ages.unfinished());
            return true;
        });
        each(after -> sql.asWorker(tx -> files.due(tx, after, PART)), this::deleteFile, result);
    }

    /** No transaction is open while S3 works. */
    private boolean deleteFile(DueFile file) {
        store.get().deleteAllVersions(file.name());
        return sql.asWorker(tx -> files.deleteRow(tx, file));
    }

    private void purgeList(Result result) {
        LocalDate day = firstKept(sql.asWorker(files::today), ages.deleteList());
        each(after -> list.get().before(day, after, PART), this::deleteEntry, result);
    }

    private boolean deleteEntry(DeleteListFile file) {
        list.get().delete(file);
        return true;
    }

    /**
     * The name of a file has only its day. So the file goes when the last moment of this day is
     * older than the limit. A limit below the age of the oldest backup does not count.
     */
    static LocalDate firstKept(LocalDate today, Duration limit) {
        return today.minusDays(Math.max(limit.toDays(), BACKUPS_KEPT.toDays()));
    }

    /**
     * Visits each file once. One with a fault waits for the next round.
     *
     * @param next the next files after this one, not more than {@link #PART}
     * @param delete true when this instance deleted it
     */
    private <T> void each(Function<Optional<T>, List<T>> next, Predicate<T> delete, Result result) {
        Optional<T> last = Optional.empty();
        do {
            List<T> part = next.apply(last);
            for (T file : part) {
                if (!canWork()) {
                    return;
                }
                try {
                    result.gone += delete.test(file) ? 1 : 0;
                } catch (ObjectStoreException e) {
                    result.add(e);
                    if (DeletionSteps.isForAll(e)) {
                        return;
                    }
                }
            }
            last = part.size() == PART ? Optional.of(part.getLast()) : Optional.empty();
        } while (last.isPresent());
    }

    private boolean canWork() {
        return !closed && mayWork.getAsBoolean();
    }

    /** Only numbers and codes. The end of the service cuts a call, and that is no fault. */
    private void write(Result result) {
        if (result.gone > 0) {
            SafeLog.info(LogEvent.OBJECT_PURGE_ENDED, count(result.gone));
        }
        if (result.faults > 0 && !closed) {
            Field[] fields =
                    result.first instanceof ObjectStoreException e
                            ? new Field[] {
                                count(result.faults),
                                new CodeField(CodeField.Name.FAILURE_CODE, e.fault())
                            }
                            : new Field[] {count(result.faults)};
            SafeLog.error(LogEvent.OBJECT_PURGE_FAILED, result.first, fields);
        }
    }

    private static NumberField count(long number) {
        return new NumberField(NumberField.Name.COUNT, number);
    }

    /** It can cut a step in the middle. The next start does this step again. */
    @Override
    @PreDestroy
    public void close() {
        closed = true;
        thread.interrupt();
    }
}
