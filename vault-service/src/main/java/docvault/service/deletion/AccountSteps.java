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
 * The first steps of the deletion of an account (docs/spec/02, section 14.2): lock the user out,
 * delete all keys, write the delete list. After them nobody can open the data, and a restore can
 * find the account again. Each step can run twice, and two threads can work on one task.
 *
 * <p>The files, the rows and the login are not here yet. So a task stays at the step KEYS, and
 * nobody can turn the function on (docs/spec/09, section 12.1).
 */
@Singleton
class AccountSteps implements DeletionRun.Steps {

    private final Sql sql;
    private final FreeVault vault;
    private final VaultClosing closing;
    private final VaultLock lock;
    private final AccountStepDao steps;
    private final Supplier<DeleteList> list;

    /** The start checks open the storage later, so each step asks for it. */
    @Inject
    AccountSteps(
            Sql sql,
            FreeVault vault,
            VaultClosing closing,
            VaultLock lock,
            AccountStepDao steps,
            Storage storage) {
        this(sql, vault, closing, lock, steps, storage::deleteList);
    }

    AccountSteps(
            Sql sql,
            FreeVault vault,
            VaultClosing closing,
            VaultLock lock,
            AccountStepDao steps,
            Supplier<DeleteList> list) {
        this.sql = sql;
        this.vault = vault;
        this.closing = closing;
        this.lock = lock;
        this.steps = steps;
        this.list = list;
    }

    @Override
    public void run(DeletionTask task) {
        runRows(task);
        addToList(task);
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
                    if (steps.lockOut(tx, task.id())) {
                        found.ifPresent(closed -> {
                            closing.close(tx, closed);
                            // The page of the account offers no cancel any more.
                            tx.changed(ChangeKind.ACCOUNT, closed.id().value());
                        });
                        // The request has ended them. This is the second wall.
                        lock.endAllOfClosing(tx);
                    }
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
                    if (steps.setKeysGone(tx, task.id())) {
                        found.ifPresent(closed -> closing.deleteKeys(tx, closed));
                    }
                });
    }

    /**
     * Not before the keys are gone: a planned deletion can be cancelled, and its entry would delete
     * the account after a restore. Each run writes it again until the next step is done. This does
     * no harm.
     */
    private void addToList(DeletionTask task) {
        Optional<Instant> now = sql.asKnownUser(task, tx -> steps.timeToList(tx, task.id()));
        if (now.isPresent()) {
            DeleteListEntry entry = new DeleteListEntry(task, now.get());
            list.get().add(entry.day(), task.id(), entry.json());
        }
    }
}
