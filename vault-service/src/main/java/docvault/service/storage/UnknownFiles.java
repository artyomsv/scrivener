package docvault.service.storage;

import docvault.service.db.Sql;
import docvault.service.log.CodeField;
import docvault.service.log.Field;
import docvault.service.log.LogEvent;
import docvault.service.log.NumberField;
import docvault.service.log.SafeLog;
import docvault.service.storage.dao.FileCheckDao;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * Counts the files in the bucket that no row names (docs/spec/02, section 12.3). For now it deletes
 * nothing: the log shows for some weeks what a deletion would take.
 */
@Singleton
public class UnknownFiles {

    /** The most files of one page. S3 gives not more. */
    static final int PAGE = 1_000;

    /** L76. */
    static final Duration WAIT = Duration.ofDays(7);

    /** L77. */
    static final Duration AFTER_MARKER = Duration.ofDays(35);

    /** L78. */
    static final int ALWAYS_PERMITTED = 3;

    /** L78. */
    static final int PERCENT = 1;

    /** L78. */
    static final int MOST_PERMITTED = 20;

    /** With so many the brake stops anyway, so the rest is not looked at a second time. */
    private static final int LOOKED_AT_TWICE = 5 * MOST_PERMITTED;

    /** The questions to the database. */
    interface Rows {

        Instant now();

        Set<ObjectName> known(List<ObjectName> names);

        boolean hasStored();
    }

    /** The numbers of one round. */
    private static final class Count {
        private long files;
        private long withoutRow;
        private long due;
        private long otherKeys;

        /** True when the work ended before the last page. Then the numbers say nothing. */
        private boolean isCut;
    }

    private final Rows rows;
    private final Supplier<FileList> bucket;

    /** The start checks open the storage later, so each round asks for it. */
    @Inject
    UnknownFiles(Sql sql, FileCheckDao files, Storage storage) {
        this(rows(sql, files), storage::fileList);
    }

    UnknownFiles(Rows rows, Supplier<FileList> bucket) {
        this.rows = rows;
        this.bucket = bucket;
    }

    /** Each question is a transaction of its own, so none is open while S3 works. */
    static Rows rows(Sql sql, FileCheckDao files) {
        return new Rows() {
            @Override
            public Instant now() {
                return sql.asWorker(files::now);
            }

            @Override
            public Set<ObjectName> known(List<ObjectName> names) {
                return sql.asWorker(tx -> files.known(tx, names));
            }

            @Override
            public boolean hasStored() {
                return sql.asWorker(files::hasStored);
            }
        };
    }

    /**
     * Counts once and writes one line to the log.
     *
     * @param mayWork false when the service ends or lost its lock. Then nothing is written
     * @return false when there is no result, so the caller tries again soon
     */
    public boolean count(BooleanSupplier mayWork) {
        Count count = new Count();
        boolean hadStored;
        boolean hasStored;
        try {
            hadStored = rows.hasStored();
            read(count, mayWork);
            hasStored = rows.hasStored();
        } catch (RuntimeException e) {
            if (mayWork.getAsBoolean()) {
                SafeLog.error(LogEvent.OBJECT_GARBAGE_STOPPED, e, code(UnknownStop.LIST_FAILED));
            }
            return false;
        }
        if ((count.isCut && count.files == 0) || !mayWork.getAsBoolean()) {
            return false;
        }
        write(count, stop(count, hadStored, hasStored));
        return true;
    }

    private void read(Count count, BooleanSupplier mayWork) {
        FileList list = bucket.get();
        Instant now = rows.now();
        boolean isMarkerOld = list.markedAt().isBefore(now.minus(AFTER_MARKER));
        list.visit(
                PAGE,
                page -> {
                    if (!mayWork.getAsBoolean()) {
                        count.isCut = true;
                        return false;
                    }
                    for (ListedFile file : withoutRow(list, count, page)) {
                        count.withoutRow++;
                        if (isMarkerOld && file.changed().isBefore(now.minus(WAIT))) {
                            count.due++;
                        }
                    }
                    return true;
                });
    }

    /**
     * The row of a file comes before its first byte. So the database is asked after the page was
     * read, and a running upload always has its row. A deletion takes the file first and then its
     * row. So a file without a row is looked at again: it can be gone since the page was read.
     */
    private List<ListedFile> withoutRow(FileList list, Count count, List<ListedFile> page) {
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
        return count.withoutRow + unknown.size() > LOOKED_AT_TWICE
                ? unknown
                : unknown.stream().filter(file -> list.isThere(file.name().orElseThrow())).toList();
    }

    /**
     * Files that still wait count too, so the line comes days before a deletion could start.
     *
     * @param hadStored the answer before the list. The first upload of all can end while it is
     *     read, and then an empty list is no fault
     */
    private static Optional<UnknownStop> stop(Count count, boolean hadStored, boolean hasStored) {
        if (count.files == 0 && hasStored && !(hadStored && count.otherKeys == 0)) {
            return Optional.of(UnknownStop.STORAGE_EMPTY);
        }
        if (count.withoutRow > 0 && !hasStored) {
            return Optional.of(UnknownStop.NO_ROWS);
        }
        return count.withoutRow > permitted(count.files)
                ? Optional.of(UnknownStop.TOO_MANY)
                : Optional.empty();
    }

    /** How many files without a row are no sign of a wrong database. */
    static long permitted(long files) {
        return Math.clamp(files * PERCENT / 100, ALWAYS_PERMITTED, MOST_PERMITTED);
    }

    private static void write(Count count, Optional<UnknownStop> stop) {
        Field[] numbers = {
            new NumberField(NumberField.Name.FILES, count.files),
            new NumberField(NumberField.Name.WITHOUT_ROW, count.withoutRow),
            new NumberField(NumberField.Name.DUE, count.due),
            new NumberField(NumberField.Name.OTHER_KEYS, count.otherKeys)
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
