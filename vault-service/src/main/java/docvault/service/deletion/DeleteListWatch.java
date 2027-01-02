package docvault.service.deletion;

import docvault.service.db.Sql;
import docvault.service.deletion.RestoredTargets.Found;
import docvault.service.deletion.dao.RestoreDao;
import docvault.service.deletion.dao.RestoredTargetDao;
import docvault.service.log.AlarmKind;
import docvault.service.log.CodeField;
import docvault.service.log.Field;
import docvault.service.log.IdField;
import docvault.service.log.LogEvent;
import docvault.service.log.NumberField;
import docvault.service.log.SafeLog;
import docvault.service.ops.InstanceGuard;
import docvault.service.storage.DeleteList;
import docvault.service.storage.DeleteListFile;
import docvault.service.storage.DeleteListNames;
import docvault.service.storage.ObjectStoreException;
import docvault.service.storage.Storage;
import io.quarkus.runtime.LaunchMode;
import io.quarkus.runtime.StartupEvent;
import jakarta.annotation.PreDestroy;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * Looks once a day for false entries of the delete list: their target lives, and nobody deletes it
 * (docs/spec/02, section 14.3). After a restore such an entry would delete it for ever. This class
 * only raises an alarm and never deletes or changes anything. A person removes the entry.
 *
 * <p>It has a thread of its own, and its first look comes an hour after the start. So neither S3
 * nor a long list slows a start. It holds the names of the list and one entry at a time.
 */
@Singleton
class DeleteListWatch {

    static final Duration FIRST = Duration.ofHours(1);
    static final Duration DAY = Duration.ofDays(1);
    static final Duration AFTER_A_FAULT = Duration.ofHours(1);
    static final Duration WITHOUT_THE_LOCK = Duration.ofMinutes(1);

    /** The most alarms of one look. Its last line has the number of all false entries. */
    static final int MOST_ALARMS = 100;

    private final Sql sql;
    private final RestoreDao restores;
    private final RestoredTargets targets;
    private final Supplier<DeleteList> list;
    private final BooleanSupplier mayWork;
    private final Thread thread;

    /** The false entries that have their alarm. Only the thread of the looks uses it. */
    private final Set<UUID> told = new HashSet<>();

    private volatile boolean closed;

    /** In a restored database a person looks at the list first, and then the plan deletes. */
    @Inject
    DeleteListWatch(
            Sql sql,
            RestoreDao restores,
            RestoredTargetDao targets,
            Storage storage,
            InstanceGuard instance,
            AfterRestore restore) {
        this(
                sql,
                restores,
                targets,
                storage::deleteList,
                () -> instance.isHeld() && restore.mayDelete());
    }

    /**
     * @param mayWork true while this instance holds the lock, and no restore waits for a person
     */
    DeleteListWatch(
            Sql sql,
            RestoreDao restores,
            RestoredTargetDao targets,
            Supplier<DeleteList> list,
            BooleanSupplier mayWork) {
        this.sql = sql;
        this.restores = restores;
        this.targets = new RestoredTargets(sql, restores, targets);
        this.list = list;
        this.mayWork = mayWork;
        this.thread =
                Thread.ofPlatform().daemon().name("delete-list-watch").unstarted(this::repeat);
    }

    /** Scheduled work is off in the tests of Quarkus (docs/spec/10, section 2). */
    void start(@Observes StartupEvent event) {
        if (LaunchMode.current() != LaunchMode.TEST) {
            thread.start();
        }
    }

    private void repeat() {
        Duration pause = FIRST;
        while (!closed) {
            try {
                Thread.sleep(pause);
            } catch (InterruptedException e) {
                return;
            }
            pause = look();
        }
    }

    /** Looks at the whole list once. Gives the time until the next look. */
    Duration look() {
        try {
            return canWork() ? lookAtAll(list.get()) : WITHOUT_THE_LOCK;
        } catch (ObjectStoreException e) {
            notChecked(e.fault(), Optional.empty());
        } catch (RuntimeException e) {
            if (!closed) {
                SafeLog.warn(
                        LogEvent.DELETE_LIST_NOT_CHECKED,
                        e,
                        new CodeField(
                                CodeField.Name.FAILURE_CODE, DeleteListFault.DATABASE_REFUSED));
            }
        }
        return AFTER_A_FAULT;
    }

    private Duration lookAtAll(DeleteList stored) {
        DeleteListNames names = stored.names(StoredDeleteList.MOST_FILES + 1);
        if (names.unknownNames() > 0) {
            notChecked(DeleteListFault.KEY_UNKNOWN, Optional.empty());
        }
        if (names.files().size() > StoredDeleteList.MOST_FILES) {
            notChecked(DeleteListFault.TOO_MANY_FILES, Optional.empty());
        }
        List<DeleteListException> faults = new ArrayList<>();
        Set<UUID> wrong = new HashSet<>();
        int alarms = 0;
        for (DeleteListFile file : names.files()) {
            if (!canWork()) {
                return WITHOUT_THE_LOCK;
            }
            Optional<StoredEntry> found = read(stored, file, faults).filter(this::isFalse);
            if (found.isPresent()) {
                wrong.add(file.name());
                Found target = targets.find(found.get().what());
                if (target.task().orElseThrow().target() == DeletionTarget.UPLOAD) {
                    sql.asWorker(tx -> {
                        restores.addRecord(tx, target.task().orElseThrow());
                        return true;
                    });
                }
                if (alarms < MOST_ALARMS && told.add(file.name())) {
                    alarms++;
                    if (closed) {
                        raise(found.get());
                    }
                }
            }
        }
        // An entry that is gone and comes back later is a new alarm.
        told.retainAll(wrong);
        if (!faults.isEmpty()) {
            notChecked(faults.getFirst().fault(), faults.getFirst().entry());
        }
        SafeLog.info(
                LogEvent.DELETE_LIST_CHECKED,
                new NumberField(NumberField.Name.COUNT, names.files().size()),
                new NumberField(NumberField.Name.WITH_TARGET, wrong.size()));
        return DAY;
    }

    /** One bad file must not hide the others. Empty also when the file is gone since then. */
    private static Optional<StoredEntry> read(
            DeleteList stored, DeleteListFile file, List<DeleteListException> faults) {
        try {
            return StoredDeleteList.bytes(stored, file)
                    .map(bytes -> StoredEntry.parse(file.name(), bytes));
        } catch (DeleteListException e) {
            if (faults.isEmpty()) {
                faults.add(e);
            }
            return Optional.empty();
        }
    }

    /**
     * The service writes an entry only after the commit that deleted the rows, for an account after
     * the one that deleted the keys. The task of an account stays until the row of its user is
     * gone. So with the entry in the hand, a target without an open task can only be there in the
     * first look when its deletion ended in between. The second look finds this out.
     */
    private boolean isFalse(StoredEntry entry) {
        Found first = targets.find(entry.what());
        return first.isThere()
                && !sql.asWorker(tx -> restores.isOpen(tx, first.task().orElseThrow()));
    }

    private boolean canWork() {
        return !closed && mayWork.getAsBoolean();
    }

    private static void raise(StoredEntry entry) {
        SafeLog.warn(
                LogEvent.SECURITY_ALARM,
                new CodeField(CodeField.Name.FAILURE_CODE, AlarmKind.FALSE_DELETE_ENTRY),
                new CodeField(CodeField.Name.TARGET_TYPE, entry.what().target()),
                new IdField(IdField.Name.ENTRY_ID, entry.name()),
                new IdField(
                        IdField.Name.REQUEST_ID,
                        entry.what().sub().map(UUID::fromString).orElse(entry.name())));
    }

    /** At the end of the service a fault says nothing about the list. */
    private void notChecked(Enum<?> fault, Optional<UUID> entry) {
        if (!closed) {
            List<Field> fields = new ArrayList<>();
            fields.add(new CodeField(CodeField.Name.FAILURE_CODE, fault));
            entry.ifPresent(name -> fields.add(new IdField(IdField.Name.ENTRY_ID, name)));
            SafeLog.warn(LogEvent.DELETE_LIST_NOT_CHECKED, fields.toArray(Field[]::new));
        }
    }

    @PreDestroy
    void close() {
        closed = true;
        thread.interrupt();
    }
}
