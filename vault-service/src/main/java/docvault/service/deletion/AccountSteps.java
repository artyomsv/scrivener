package docvault.service.deletion;

import docvault.service.db.ChangeKind;
import docvault.service.db.Sql;
import docvault.service.deletion.dao.AccountStepDao;
import docvault.service.session.VaultLock;
import docvault.service.storage.DeleteList;
import docvault.service.storage.Storage;
import docvault.service.vault.VaultClosing;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.time.Instant;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * The deletion of an account (docs/spec/02, section 14.2): lock the user out, delete all keys,
 * write the delete list. After that nobody can open the data, and a restore can find the account
 * again. Then {@link AccountData} deletes the files and the rows. Each step can run twice, and two
 * threads can work on one task.
 *
 * <p>The login is not here yet. So a task stays at the step ROWS, and nobody can turn the function
 * on (docs/spec/09, section 12.1).
 */
@Singleton
class AccountSteps implements DeletionRun.Steps {

    private final Sql sql;
    private final FreeVault vault;
    private final VaultClosing closing;
    private final VaultLock lock;
    private final AccountStepDao steps;
    private final Supplier<DeleteList> list;
    private final AccountData data;

    /** The start checks open the storage later, so each step asks for it. */
    @Inject
    AccountSteps(
            Sql sql,
            FreeVault vault,
            VaultClosing closing,
            VaultLock lock,
            AccountStepDao steps,
            Storage storage,
            AccountData data) {
        this(sql, vault, closing, lock, steps, storage::deleteList, data);
    }

    AccountSteps(
            Sql sql,
            FreeVault vault,
            VaultClosing closing,
            VaultLock lock,
            AccountStepDao steps,
            Supplier<DeleteList> list,
            AccountData data) {
        this.sql = sql;
        this.vault = vault;
        this.closing = closing;
        this.lock = lock;
        this.steps = steps;
        this.list = list;
        this.data = data;
    }

    @Override
    public void run(DeletionTask task) {
        runRows(task);
        if (addToList(task)) {
            data.delete(task);
        }
    }

    /** Without S3, the keys still go. The entry waits then, and nothing comes before it. */
    @Override
    public void runRows(DeletionTask task) {
        if (task.step() == DeletionStep.NEW) {
            lockOut(task);
        }
        if (task.step() == DeletionStep.NEW || task.step() == DeletionStep.LOCKED_OUT) {
            deleteKeys(task);
        }
    }

    /** Does nothing when the person has cancelled the deletion. */
    private void lockOut(DeletionTask task) {
        vault.hold(
                task,
                (tx, found) -> {
                    if (!steps.lockOut(tx, task.id())) {
                        return false;
                    }
                    found.ifPresent(closed -> {
                        closing.close(tx, closed);
                        // The page of the account offers no cancel any more.
                        tx.changed(ChangeKind.ACCOUNT, closed.id().value());
                    });
                    // The request has ended them. This is the second wall.
                    lock.endAllOfClosing(tx);
                    return true;
                });
    }

    /**
     * Does nothing when the user is not locked out. The open vault leaves the memory first, also
     * after a stop between the two steps.
     */
    private void deleteKeys(DeletionTask task) {
        task.vault().ifPresent(lock::dropWithoutSession);
        vault.hold(
                task,
                (tx, found) -> {
                    if (!steps.setKeysGone(tx, task.id())) {
                        return false;
                    }
                    found.ifPresent(closed -> closing.deleteKeys(tx, closed));
                    return true;
                });
    }

    /**
     * Not before the keys are gone: a planned deletion can be cancelled, and its entry would delete
     * the account after a restore. Each run writes it again before it deletes a file or a row. This
     * does no harm, and so nothing goes without an entry.
     *
     * @return false when the keys were not gone at this question. Another worker can have deleted
     *     them since, and its entry can still be on the way. So this run deletes nothing
     */
    private boolean addToList(DeletionTask task) {
        Optional<Instant> now = sql.asKnownUser(task, tx -> steps.timeToList(tx, task.id()));
        if (now.isEmpty()) {
            return false;
        }
        DeleteListEntry entry = new DeleteListEntry(task, now.get());
        list.get().add(entry.day(), task.id(), entry.json());
        return true;
    }
}
