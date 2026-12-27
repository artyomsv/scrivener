package docvault.service.storage;

import docvault.service.db.Sql;
import docvault.service.log.CodeField;
import docvault.service.log.Field;
import docvault.service.log.LogEvent;
import docvault.service.log.NumberField;
import docvault.service.log.SafeLog;
import docvault.service.storage.dao.FileCheckDao;
import docvault.service.storage.dao.InstallationDao;
import docvault.service.storage.dao.UnknownObjectDao;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * Counts the files in the bucket that no row names, and deletes the old ones of them when the
 * configuration permits it (docs/spec/02, section 12.3). A stop stays in the database until a
 * person has looked. Only a list that breaks stops nothing but its own round.
 */
@Singleton
public class UnknownFiles {

    /** The most files of one page. S3 gives not more. */
    static final int PAGE = 1_000;

    /** L78. */
    static final int ALWAYS_PERMITTED = 3;

    /** L78. */
    static final int PERCENT = 1;

    /** L78. */
    static final int MOST_PERMITTED = 20;

    /** L79. */
    static final Duration COUNT_LATE = Duration.ofDays(3);

    /** L80. Longer without a full count, and nobody knows what was in between. */
    static final Duration COUNT_GAP = Duration.ofDays(200);

    /** With so many the brake stops anyway, so the rest is not looked at a second time. */
    private static final int LOOKED_AT_TWICE = 5 * MOST_PERMITTED;

    private final GarbageRows rows;
    private final Supplier<FileList> bucket;
    private final Supplier<ObjectStore> files;

    /** True while a stop is not in the database yet, because it did not answer. */
    private boolean isStopOwed;

    /** The start checks open the storage later, so each round asks for it. */
    @Inject
    UnknownFiles(
            Sql sql,
            FileCheckDao check,
            InstallationDao installation,
            UnknownObjectDao unknown,
            Storage storage) {
        this(
                new GarbageRows.InDatabase(sql, check, installation, unknown),
                storage::fileList,
                storage::files);
    }

    UnknownFiles(GarbageRows rows, Supplier<FileList> bucket, Supplier<ObjectStore> files) {
        this.rows = rows;
        this.bucket = bucket;
        this.files = files;
    }

    /**
     * Counts once and writes the numbers to the log.
     *
     * @param mayWork false when the service ends or lost its lock. Then nothing is written
     * @return false when there is no result, so the caller tries again soon
     */
    public boolean count(BooleanSupplier mayWork) {
        return round(false, mayWork);
    }

    /** As {@link #count}. Then it deletes the old files, if nothing stops it. */
    public boolean countAndDelete(BooleanSupplier mayWork) {
        return round(true, mayWork);
    }

    private boolean round(boolean mayDelete, BooleanSupplier mayWork) {
        try {
            if (isStopOwed) {
                keepStop();
            }
            // The first upload of all can end during the list. Then an empty list is no fault.
            boolean hadStored = rows.hasStored();
            UnknownCount count = read(mayWork);
            if (count.isCut || !mayWork.getAsBoolean()) {
                return false;
            }
            Optional<UnknownStop> stop = stop(count, hadStored, mayDelete);
            write(count, stop);
            if (stop.isPresent()) {
                keepStop();
            }
            rows.setCounted(
                    count.withoutRow(),
                    List.copyOf(rows.remembered(COUNT_GAP).keySet()),
                    count.fresh());
            return stop.isPresent() || !mayDelete || delete(count, mayWork);
        } catch (RuntimeException e) {
            if (mayWork.getAsBoolean()) {
                SafeLog.error(LogEvent.OBJECT_GARBAGE_STOPPED, e, code(UnknownStop.LIST_FAILED));
                warnWhenLate();
                rows.setCounted(0, List.of(), List.of());
            }
            return false;
        }
    }

    /** The line of the reason comes before this, because the database can refuse the stop. */
    private void keepStop() {
        isStopOwed = true;
        rows.stop();
        isStopOwed = false;
    }

    /** One broken list is no danger. But after some days nobody sees any more what is wrong. */
    private void warnWhenLate() {
        boolean isLate;
        try {
            isLate = rows.isCountLate(COUNT_LATE);
        } catch (RuntimeException _) {
            // The database is away. The line before this one has the fault, and nothing can work.
            return;
        }
        if (isLate) {
            SafeLog.error(LogEvent.OBJECT_GARBAGE_NOT_COUNTED, null);
        }
    }

    /** A stop does not end the wait of a file, but a gap between two counts starts it anew. */
    private UnknownCount read(BooleanSupplier mayWork) {
        FileList list = bucket.get();
        UnknownCount count =
                new UnknownCount(rows.now(), list.markedAt(), rows.remembered(COUNT_GAP));
        list.visit(
                PAGE,
                page -> {
                    if (!mayWork.getAsBoolean()) {
                        count.isCut = true;
                        return false;
                    }
                    withoutRow(list, count, page).forEach(count::add);
                    return true;
                });
        return count;
    }

    /**
     * The row of a file comes before its first byte. So the database is asked after the page was
     * read, and a running upload always has its row. A deletion takes the file first and then its
     * row. So a file without a row is looked at again: it can be gone since the page was read.
     */
    private List<ListedFile> withoutRow(FileList list, UnknownCount count, List<ListedFile> page) {
        List<ListedFile> ours = page.stream().filter(file -> file.name().isPresent()).toList();
        count.files += ours.size();
        count.otherKeys += page.size() - ours.size();
        if (ours.isEmpty()) {
            return ours;
        }
        Set<ObjectName> known =
                rows.known(ours.stream().map(file -> file.name().orElseThrow()).toList());
        List<ListedFile> unknown =
                ours.stream().filter(file -> !known.contains(file.name().orElseThrow())).toList();
        return count.withoutRow() + unknown.size() > LOOKED_AT_TWICE
                ? unknown
                : unknown.stream().filter(file -> list.isThere(file.name().orElseThrow())).toList();
    }

    /**
     * Files that still wait count too, so the line comes days before a deletion could start.
     *
     * @param hadStored the answer before the list was read
     * @param mayDelete while it is false, an earlier stop has nothing to stop. So it gives no line
     */
    private Optional<UnknownStop> stop(UnknownCount count, boolean hadStored, boolean mayDelete) {
        GarbageState state = rows.state();
        boolean isNormal = count.withoutRow() <= permitted(count.files);
        Optional<UnknownStop> stop = Optional.empty();
        boolean hasStored = rows.hasStored();
        if (count.files == 0 && hadStored && hasStored) {
            stop = Optional.of(UnknownStop.STORAGE_EMPTY);
        } else if (count.withoutRow() > 0 && !hasStored) {
            stop = Optional.of(UnknownStop.NO_ROWS);
        } else if (!isNormal && count.withoutRow() > state.permitted()) {
            stop = Optional.of(UnknownStop.TOO_MANY);
        }
        if (stop.isPresent()) {
            return stop;
        }
        if (state.permitted() > 0) {
            // It shrinks with the files, and a typing error of the person lasts only until here.
            rows.lowerPermission(isNormal ? 0 : (int) count.withoutRow());
        }
        return state.isStopped() && mayDelete
                ? Optional.of(UnknownStop.NOT_RELEASED)
                : Optional.empty();
    }

    /**
     * The database is asked again directly before each file. A file with a fault of its own does
     * not stop the others.
     */
    private boolean delete(UnknownCount count, BooleanSupplier mayWork) {
        long gone = 0;
        ObjectStoreException fault = null;
        try {
            for (ObjectName name : count.due()) {
                if (!mayWork.getAsBoolean()) {
                    return false;
                }
                if (!rows.known(List.of(name)).isEmpty()) {
                    write(count, Optional.of(UnknownStop.ROW_CAME));
                    keepStop();
                    return true;
                }
                try {
                    files.get().deleteAllVersions(name);
                    gone++;
                } catch (ObjectStoreException e) {
                    fault = e;
                    if (e.fault() != StoreFault.OTHER) {
                        break;
                    }
                }
            }
            return fault == null;
        } finally {
            writeEnd(gone, fault);
        }
    }

    private static void writeEnd(long gone, ObjectStoreException fault) {
        if (gone > 0) {
            SafeLog.info(
                    LogEvent.OBJECT_GARBAGE_DELETED, new NumberField(NumberField.Name.COUNT, gone));
        }
        if (fault != null) {
            SafeLog.error(
                    LogEvent.OBJECT_GARBAGE_FAILED,
                    fault,
                    new CodeField(CodeField.Name.FAILURE_CODE, fault.fault()));
        }
    }

    /** How many files without a row are no sign of a wrong database. */
    static long permitted(long files) {
        return Math.clamp(files * PERCENT / 100, ALWAYS_PERMITTED, MOST_PERMITTED);
    }

    private static void write(UnknownCount count, Optional<UnknownStop> stop) {
        Field[] numbers = {
            new NumberField(NumberField.Name.FILES, count.files),
            new NumberField(NumberField.Name.WITHOUT_ROW, count.withoutRow()),
            new NumberField(NumberField.Name.DUE, count.due().size()),
            new NumberField(NumberField.Name.OTHER_KEYS, count.otherKeys),
            new NumberField(NumberField.Name.LEFT_OUT, count.leftOut())
        };
        if (stop.isEmpty()) {
            SafeLog.info(LogEvent.OBJECT_GARBAGE_COUNTED, numbers);
            return;
        }
        SafeLog.error(
                LogEvent.OBJECT_GARBAGE_STOPPED,
                null,
                Stream.concat(Stream.of(numbers), Stream.of(code(stop.get())))
                        .toArray(Field[]::new));
    }

    private static Field code(UnknownStop stop) {
        return new CodeField(CodeField.Name.FAILURE_CODE, stop);
    }
}
