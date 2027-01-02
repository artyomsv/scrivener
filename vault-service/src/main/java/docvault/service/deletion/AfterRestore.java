package docvault.service.deletion;

import docvault.service.db.Sql;
import docvault.service.db.Tx;
import docvault.service.deletion.RestoredTargets.Found;
import docvault.service.deletion.dao.RestoreDao;
import docvault.service.deletion.dao.RestoreState;
import docvault.service.deletion.dao.RestoredTargetDao;
import docvault.service.deletion.dao.TaskRow;
import docvault.service.log.CodeField;
import docvault.service.log.ListHash;
import docvault.service.log.LogEvent;
import docvault.service.log.NumberField;
import docvault.service.log.SafeLog;
import docvault.service.storage.DeleteList;
import docvault.service.storage.ObjectStoreException;
import docvault.service.storage.Storage;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Start check 12 (docs/spec/09, section 13): in a restored database the service deletes again what
 * the delete list names, before it is ready (docs/spec/02, section 14.3). An entry deletes a record
 * for ever. So this needs the mark of after-restore.sql and the yes of a person to exactly this
 * list. A normal start asks the database once and S3 for nothing.
 */
@Singleton
public class AfterRestore {

    private final Sql sql;
    private final RestoreDao restores;
    private final RestoredTargets targets;
    private final Supplier<DeleteList> list;

    /** Nothing is waited for any more. A restore needs a new start of the service. */
    private volatile boolean over;

    /** The reason in the last line of the log, or null. */
    private Enum<?> told;

    /** Only the thread of DeletionRun uses it. */
    private boolean hasRead;

    /** The number in the last line about unlock methods. Only the thread of DeletionRun uses it. */
    private int toldLeftOut;

    /** The start checks open the storage later, so each question asks for it. */
    @Inject
    AfterRestore(Sql sql, RestoreDao restores, RestoredTargetDao targets, Storage storage) {
        this(sql, restores, targets, storage::deleteList);
    }

    AfterRestore(
            Sql sql, RestoreDao restores, RestoredTargetDao targets, Supplier<DeleteList> list) {
        this.sql = sql;
        this.restores = restores;
        this.targets = new RestoredTargets(sql, restores, targets);
        this.list = list;
    }

    /**
     * For the ready path: true when no confirmation, no plan and no record is waited for. An
     * account does not wait for Keycloak.
     */
    public boolean isOver() {
        if (!over) {
            tell(sql.asWorker(restores::read));
        }
        return over;
    }

    /**
     * False while a person or the plan must come first. Then nothing may be deleted. Also false
     * without an answer of the database: it must not end the thread of {@link ObjectPurge}.
     */
    boolean mayDelete() {
        try {
            return over || !sql.asWorker(restores::read).isMarked();
        } catch (RuntimeException e) {
            return false;
        }
    }

    /**
     * Makes the tasks of the confirmed list when this is a restored database. Only the thread of
     * {@link DeletionRun} calls it, before each task.
     *
     * @return false while a person or the plan must come first. Then the log says why
     */
    boolean settle() {
        if (over) {
            return true;
        }
        try {
            RestoreState state = sql.asWorker(restores::read);
            if (state.isMarked()) {
                plan(state);
                state = sql.asWorker(restores::read);
            } else {
                sql.asWorker(restores::forgetMethods);
            }
            tell(state);
            return !state.isMarked();
        } catch (DeleteListException e) {
            tell(e.fault());
        } catch (ObjectStoreException e) {
            tell(e.fault());
        }
        return false;
    }

    private void plan(RestoreState state) {
        ListHash confirmed =
                state.confirmed()
                        .map(ListHash::new)
                        .orElseThrow(() -> new DeleteListException(DeleteListFault.NOT_CONFIRMED));
        if (!hasRead) {
            hasRead = true;
            tell(DeleteListFault.LIST_IS_READ);
        }
        StoredDeleteList stored = StoredDeleteList.read(list.get());
        if (!stored.hash().equals(confirmed)) {
            throw new DeleteListException(DeleteListFault.LIST_CHANGED);
        }
        Map<StoredEntry.What, Found> found = targets.find(stored.entries());
        // Before the commit: after a stop behind it no later start would write this line.
        tellLeftOut(found);
        int planned = sql.asWorker(tx -> add(tx, confirmed, found.values()));
        SafeLog.info(
                LogEvent.AFTER_RESTORE_PLANNED, new NumberField(NumberField.Name.COUNT, planned));
    }

    /**
     * All tasks and the end of the mark are one transaction. So after a stop in the middle the next
     * start begins again.
     */
    private int add(Tx tx, ListHash confirmed, Collection<Found> found) {
        if (!restores.end(tx, confirmed.text())) {
            throw new DeleteListException(DeleteListFault.LIST_CHANGED);
        }
        int planned = 0;
        for (Found target : found) {
            if (target.task().isPresent() && addOne(tx, target.task().get(), target.isThere())) {
                planned++;
            }
        }
        return planned;
    }

    /** A deletion that runs already goes on, and the service waits for it too. */
    private boolean addOne(Tx tx, TaskRow task, boolean isThere) {
        return switch (task.target()) {
            case ACCOUNT -> {
                if (!restores.waitForAccount(tx, task.sub())) {
                    restores.addAccount(tx, task);
                }
                yield true;
            }
            case UPLOAD, DOCUMENT -> {
                boolean isRunning = restores.waitForRecord(tx, task);
                if (isThere) {
                    restores.addRecord(tx, task);
                }
                yield isRunning || isThere;
            }
            // Only an open vault can delete a method (docs/spec/01, section 6.2). Until then its
            // task says that the method is an old one. The backup can have this task already.
            case UNLOCK_METHOD -> {
                if (isThere && !restores.isOpen(tx, task)) {
                    restores.addRecord(tx, task);
                }
                yield false;
            }
            default -> throw new IllegalStateException("this target has no steps yet");
        };
    }

    /** Old vault codes and recovery keys are there again. Somebody must tell their users. */
    private void tellLeftOut(Map<StoredEntry.What, Found> found) {
        List<StoredEntry.What> methods =
                found.keySet().stream()
                        .filter(what -> what.target() == DeletionTarget.UNLOCK_METHOD)
                        .filter(what -> found.get(what).isThere())
                        .toList();
        if (methods.size() != toldLeftOut) {
            toldLeftOut = methods.size();
            SafeLog.warn(
                    LogEvent.AFTER_RESTORE_LEFT_OUT,
                    new CodeField(CodeField.Name.TARGET_TYPE, DeletionTarget.UNLOCK_METHOD),
                    new NumberField(NumberField.Name.COUNT, methods.size()));
        }
    }

    /** While the mark is there, {@link #settle()} says the reason. */
    private void tell(RestoreState state) {
        if (state.isMarked()) {
            return;
        }
        if (state.open() > 0) {
            tell(DeleteListFault.DELETIONS_OPEN);
        } else {
            end();
        }
    }

    /** The log has one line for each change, not for each question. */
    private synchronized void tell(Enum<?> reason) {
        if (!over && told != reason) {
            told = reason;
            SafeLog.warn(
                    LogEvent.AFTER_RESTORE_WAITS,
                    new CodeField(CodeField.Name.FAILURE_CODE, reason));
        }
    }

    /** A normal start has told nothing, so it has no line here either. */
    private synchronized void end() {
        if (!over && told != null) {
            SafeLog.info(LogEvent.AFTER_RESTORE_ENDED);
        }
        over = true;
    }
}
